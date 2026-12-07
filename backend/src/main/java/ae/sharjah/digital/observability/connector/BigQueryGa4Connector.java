package ae.sharjah.digital.observability.connector;

import ae.sharjah.digital.observability.domain.CollectionBatch;
import ae.sharjah.digital.observability.domain.MetricObservation;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.auth.oauth2.GoogleCredentials;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

/** Read-only GA4 intraday aggregates. No raw user or transaction identifiers leave BigQuery. */
@Component
@ConditionalOnExpression("${monitoring.bigquery.enabled:false} && !${monitoring.demo.enabled:false}")
public class BigQueryGa4Connector implements MonitoringConnector {
    private static final Logger LOG = LoggerFactory.getLogger(BigQueryGa4Connector.class);
    private final RestTemplate http;
    private final ObjectMapper json;
    private final String project, dataset, location, credentialsPath, web, android, ios, homeScreen;
    private final ZoneId zone;
    private final long interval, maximumBytes, lag;
    private GoogleCredentials credentials;
    @Value("${monitoring.bigquery.job-timeout-ms:60000}")
    private long jobTimeoutMillis=60000L;

    public BigQueryGa4Connector(@org.springframework.beans.factory.annotation.Qualifier("bigQueryRestTemplate") RestTemplate http, ObjectMapper json,
            @Value("${monitoring.bigquery.project-id:}") String project,
            @Value("${monitoring.bigquery.dataset-id:}") String dataset,
            @Value("${monitoring.bigquery.location:}") String location,
            @Value("${monitoring.bigquery.credentials-path:}") String credentialsPath,
            @Value("${monitoring.ga4.credentials-path:}") String ga4Credentials,
            @Value("${monitoring.ga4.streams.web:}") String web,
            @Value("${monitoring.ga4.streams.android:}") String android,
            @Value("${monitoring.ga4.streams.ios:}") String ios,
            @Value("${monitoring.bigquery.property-timezone:Asia/Dubai}") String timezone,
            @Value("${monitoring.bigquery.interval-ms:300000}") long interval,
            @Value("${monitoring.bigquery.maximum-bytes-billed:1073741824}") long maximumBytes,
            @Value("${monitoring.bigquery.lag-seconds:120}") long lag,
            @Value("${monitoring.bigquery.home-screen-name:home_page}") String homeScreen) {
        this.http = http; this.json = json;
        this.project = project.trim(); this.dataset = dataset.trim(); this.location = location.trim();
        this.credentialsPath = credentialsPath.trim().isEmpty() ? ga4Credentials : credentialsPath;
        this.web = web.trim(); this.android = android.trim(); this.ios = ios.trim();
        this.zone = ZoneId.of(timezone);
        this.interval = Math.max(300000L, interval);
        this.maximumBytes = maximumBytes; this.lag = Math.max(0L, lag);
        this.homeScreen = homeScreen.trim();
    }

    @Override public String sourceName() { return "BIGQUERY"; }
    @Override public long minimumIntervalMillis() { return interval; }

    private void validate() {
        List<String> invalid = new ArrayList<>();
        if (!project.matches("[a-z][a-z0-9-]{4,28}[a-z0-9]")) invalid.add("project-id");
        if (!dataset.matches("[A-Za-z0-9_]+")) invalid.add("dataset-id");
        if (!location.matches("[A-Za-z0-9-]+")) invalid.add("location");
        if (maximumBytes <= 0) invalid.add("maximum-bytes-billed");
        if (homeScreen.isEmpty()) invalid.add("home-screen-name");
        if (!web.matches("[0-9]+")) invalid.add("ga4.streams.web");
        if (!android.matches("[0-9]+")) invalid.add("ga4.streams.android");
        if (!ios.matches("[0-9]+")) invalid.add("ga4.streams.ios");
        if (web.equals(android) || web.equals(ios) || android.equals(ios)) invalid.add("duplicate-stream-ids");
        if (!invalid.isEmpty()) {
            LOG.error("event=bigquery_invalid_configuration invalid_fields={}", String.join(",", invalid));
            throw new BigQueryCollectionException(BigQueryCollectionException.Category.INVALID_CONFIG);
        }
    }

    private GoogleCredentials credentials() throws Exception {
        if (credentials == null) {
            GoogleCredentials loaded;
            if (credentialsPath.trim().isEmpty()) loaded = GoogleCredentials.getApplicationDefault();
            else try (InputStream in = Files.newInputStream(Paths.get(credentialsPath.trim()))) {
                loaded = GoogleCredentials.fromStream(in);
            }
            credentials = loaded.createScoped(Collections.singleton("https://www.googleapis.com/auth/bigquery"));
        }
        credentials.refreshIfExpired();
        if (credentials.getAccessToken() == null) credentials.refresh();
        return credentials;
    }

    public Instant latestAvailableEnd() {
        return Instant.now().minusSeconds(lag).truncatedTo(ChronoUnit.MINUTES);
    }

    @Override public CollectionBatch collect() {
        Instant end = latestAvailableEnd();
        return collectWindow(end.minusSeconds(1800), end);
    }

    /** Serialize only BigQuery jobs; other source collectors remain independent. */
    public synchronized CollectionBatch collectWindow(Instant start, Instant end) {
        try {
            validate();
            if (!start.isBefore(end) || end.isAfter(latestAvailableEnd())
                    || java.time.Duration.between(start, end).compareTo(java.time.Duration.ofDays(7)) > 0)
                throw new IllegalArgumentException("Unsupported BigQuery reporting window");
            JsonNode root = executeQuery(start, end, 0);
            List<MetricObservation> observations = new ArrayList<>();
            for (JsonNode row : root.path("rows")) {
                JsonNode fields = row.path("f");
                String platform = fields.path(0).path("v").asText();
                String metric = fields.path(1).path("v").asText();
                if (!platform.matches("WEB|ANDROID|IOS") || !metric.matches("[a-z][a-z0-9_]*")
                        || fields.path(2).path("v").isNull() || fields.path(2).path("v").isMissingNode())
                    throw new BigQueryCollectionException(BigQueryCollectionException.Category.INVALID_RESULT);
                String metricScope = fields.path(3).path("v").asText();
                boolean auditScope = metricScope.matches("STARTUP_(SCREEN|CLASS|BEFORE_EVENT|NO_SCREEN_EVENT):(unknown|multiple|v_[A-Za-z_][A-Za-z0-9_.$-]{0,63})");
                if (auditScope && (!metric.equals("audit_observed_sessions") || platform.equals("WEB")))
                    throw new BigQueryCollectionException(BigQueryCollectionException.Category.INVALID_RESULT);
                if (!metricScope.equals("GA4_INTRADAY") && !metricScope.matches("APP_VERSION:[A-Za-z0-9][A-Za-z0-9._+-]{0,63}") && !auditScope)
                    throw new BigQueryCollectionException(BigQueryCollectionException.Category.INVALID_RESULT);
                double value = Double.parseDouble(fields.path(2).path("v").asText());
                if (!Double.isFinite(value) || value < 0) throw new BigQueryCollectionException(BigQueryCollectionException.Category.INVALID_RESULT);
                observations.add(new MetricObservation(sourceName(), platform, metricScope, metric, value,
                        BigQueryPerformanceSql.metricUnit(metric),
                        start, end, false));
            }
            BigQueryAggregateValidator.validate(observations);
            java.util.Set<String> reportedPlatforms = new java.util.HashSet<>();
            for (MetricObservation observation : observations) reportedPlatforms.add(observation.platform);
            LOG.info("event=bigquery_ga4_aggregated observations={} bytes_processed={} window_start={} window_end={}",
                    observations.size(), root.path("totalBytesProcessed").asText("unknown"), start, end);
            return new CollectionBatch(sourceName(), observations, !observations.isEmpty() && reportedPlatforms.size() < 3);
        } catch (Exception failure) {
            throw new IllegalStateException("BigQuery GA4 collection failed", failure);
        }
    }

    /** Historical buckets are event-time intervals, not sums of rolling snapshots. */
    public synchronized CollectionBatch collectHistory(Instant start, Instant end, int bucketSeconds) {
        try {
            validate();
            long seconds = java.time.Duration.between(start, end).getSeconds();
            if (seconds <= 0 || seconds > 86400 || end.isAfter(latestAvailableEnd())
                    || (bucketSeconds != 300 && bucketSeconds != 900 && bucketSeconds != 3600)
                    || seconds % bucketSeconds != 0 || seconds / bucketSeconds > 96)
                throw new IllegalArgumentException("Invalid history window");
            JsonNode root = executeQuery(start, end, bucketSeconds);
            List<MetricObservation> observations = new ArrayList<>();
            java.util.Set<String> unique = new java.util.HashSet<>();
            for (JsonNode row : root.path("rows")) {
                JsonNode fields = row.path("f");
                String platform = fields.path(0).path("v").asText();
                String metric = fields.path(1).path("v").asText();
                double value = Double.parseDouble(fields.path(2).path("v").asText());
                long bucket = Long.parseLong(fields.path(3).path("v").asText());
                if (!platform.matches("WEB|ANDROID|IOS") || !BigQueryHistorySql.METRICS.contains(metric)
                        || !Double.isFinite(value) || value < 0 || (!metric.endsWith("_ms") && value != Math.floor(value))
                        || bucket < 0 || bucket >= seconds / bucketSeconds || !unique.add(platform+"|"+metric+"|"+bucket))
                    throw new BigQueryCollectionException(BigQueryCollectionException.Category.INVALID_RESULT);
                Instant bucketStart = start.plusSeconds(bucket * bucketSeconds);
                observations.add(new MetricObservation(sourceName(), platform, "GA4_HISTORY", metric, value,
                        BigQueryPerformanceSql.metricUnit(metric), bucketStart, bucketStart.plusSeconds(bucketSeconds), false));
            }
            LOG.info("event=bigquery_ga4_history observations={} bytes_processed={} window_start={} window_end={} bucket_seconds={}",
                    observations.size(), root.path("totalBytesProcessed").asText("unknown"), start, end, bucketSeconds);
            return new CollectionBatch(sourceName(), observations);
        } catch (Exception failure) {
            throw new IllegalStateException("BigQuery history collection failed", failure);
        }
    }

    /** On-demand catalog, never persisted in the rolling metric store. */
    public synchronized List<java.util.Map<String,Object>> collectExplorer(Instant start, Instant end) {
        try {
            validate();
            if (!start.isBefore(end) || end.isAfter(latestAvailableEnd())
                    || java.time.Duration.between(start,end).compareTo(java.time.Duration.ofDays(7))>0)
                throw new IllegalArgumentException("Unsupported explorer window");
            JsonNode root=executeQuery(start,end,-1);
            JsonNode rows=root.path("rows");
            if(rows.size()>5000) throw new BigQueryCollectionException(BigQueryCollectionException.Category.PAGINATED_RESULT);
            List<java.util.Map<String,Object>> result=new ArrayList<>();
            java.util.Set<String> unique=new java.util.HashSet<>();
            for(JsonNode row:rows){
                JsonNode fields=row.path("f");
                String platform=fields.path(0).path("v").asText();
                String kind=fields.path(1).path("v").asText();
                String label=fields.path(2).path("v").asText();
                String detail=fields.path(3).path("v").asText();
                String version=fields.path(4).path("v").asText();
                long events=Long.parseLong(fields.path(5).path("v").asText());
                long sessions=Long.parseLong(fields.path(6).path("v").asText());
                long users=Long.parseLong(fields.path(7).path("v").asText());
                String safe="unknown|v_[A-Za-z0-9_.$+-]{1,64}";
                if(!platform.matches("WEB|ANDROID|IOS")||!kind.matches("EVENT|SCREEN|PARAMETER")||!label.matches(safe)
                        ||(!detail.isEmpty()&&!detail.matches(safe))||(!version.isEmpty()&&!version.matches(safe))
                        ||events<=0||sessions<0||users<0||sessions>events||users>events
                        ||!unique.add(platform+"|"+kind+"|"+label+"|"+detail+"|"+version))
                    throw new BigQueryCollectionException(BigQueryCollectionException.Category.INVALID_RESULT);
                java.util.Map<String,Object> item=new java.util.LinkedHashMap<>();
                item.put("platform",platform); item.put("kind",kind); item.put("label",label);
                item.put("detail",detail); item.put("version",version); item.put("events",events);
                item.put("sessions",sessions); item.put("users",users);
                result.add(item);
            }
            LOG.info("event=bigquery_explorer rows={} bytes_processed={} window_start={} window_end={}",result.size(),root.path("totalBytesProcessed").asText("unknown"),start,end);
            return result;
        } catch(Exception failure) {
            throw new IllegalStateException("BigQuery explorer failed",failure);
        }
    }

    public synchronized List<java.util.Map<String,Object>> collectScreenFlow(Instant start,Instant end) {
        try {
            validate();
            if(!start.isBefore(end)||end.isAfter(latestAvailableEnd())
                    ||java.time.Duration.between(start,end).compareTo(java.time.Duration.ofDays(7))>0)
                throw new IllegalArgumentException("Invalid screen flow window");
            JsonNode root=executeQuery(start,end,-3);
            List<java.util.Map<String,Object>> result=ScreenFlowResultParser.parse(root.path("rows"));
            LOG.info("event=bigquery_screen_flow rows={} window_start={} window_end={}",result.size(),start,end);
            return result;
        }catch(Exception failure){throw new IllegalStateException("BigQuery screen flow failed",failure);}
    }

    public synchronized List<java.util.Map<String,Object>> collectJourney(Instant start,Instant end,
            ae.sharjah.digital.observability.domain.JourneyDefinition definition) {
        try {
            validate();
            if(!start.isBefore(end)||end.isAfter(latestAvailableEnd())
                    ||java.time.Duration.between(start,end).compareTo(java.time.Duration.ofDays(7))>0
                    ||java.time.Duration.between(start,end).toMinutes()<=definition.followupMinutes)
                throw new IllegalArgumentException("Invalid journey window");
            JsonNode root=executeQuery(start,end,-2,definition);
            List<java.util.Map<String,Object>> result=new ArrayList<>();
            long previous=Long.MAX_VALUE;
            for(JsonNode row:root.path("rows")){
                JsonNode f=row.path("f");
                int idx=Integer.parseInt(f.path(0).path("v").asText());
                long reached=Long.parseLong(f.path(1).path("v").asText());
                long events=Long.parseLong(f.path(2).path("v").asText());
                long keyed=Long.parseLong(f.path(3).path("v").asText());
                if(idx!=result.size()||idx>=definition.stages.size()||reached<0||reached>previous||keyed<reached||events<keyed)
                    throw new BigQueryCollectionException(BigQueryCollectionException.Category.INVALID_RESULT);
                java.util.Map<String,Object> item=new java.util.LinkedHashMap<>();
                item.put("stage",definition.stages.get(idx));item.put("reached",reached);
                item.put("observedEvents",events);item.put("keyedEvents",keyed);
                String[] names={"averageMs","p50Ms","p95Ms","p99Ms","elapsedAverageMs","elapsedP50Ms","elapsedP95Ms","elapsedP99Ms"};
                for(int j=0;j<names.length;j++){
                    JsonNode value=f.path(j+4).path("v");
                    if(value.isNull()){
                        if(idx>0&&reached>0)throw new BigQueryCollectionException(BigQueryCollectionException.Category.INVALID_RESULT);
                        item.put(names[j],null);continue;
                    }
                    double n=Double.parseDouble(value.asText());
                    if(!Double.isFinite(n)||n<0||n>definition.followupMinutes*60000L||idx==0||reached==0)
                        throw new BigQueryCollectionException(BigQueryCollectionException.Category.INVALID_RESULT);
                    item.put(names[j],n);
                }
                previous=reached;result.add(item);
            }
            if(result.size()!=definition.stages.size())throw new BigQueryCollectionException(BigQueryCollectionException.Category.INVALID_RESULT);
            LOG.info("event=bigquery_journey platform={} correlation={} stages={} bytes_processed={} window_start={} window_end={}",
                    definition.platform,definition.correlation,result.size(),root.path("totalBytesProcessed").asText("unknown"),start,end);
            return result;
        }catch(Exception failure){throw new IllegalStateException("BigQuery journey failed",failure);}
    }

    public synchronized List<java.util.Map<String,Object>> collectServiceUsage(Instant start,Instant end,
            ae.sharjah.digital.observability.domain.ServiceUsageDefinition definition) {
        try {
            validate();
            if(!start.isBefore(end)||end.isAfter(latestAvailableEnd())||java.time.Duration.between(start,end).compareTo(java.time.Duration.ofDays(7))>0)
                throw new IllegalArgumentException("Invalid service usage window");
            JsonNode root=executeQuery(start,end,definition.isHistory()?-6:-4,null,definition);
            List<java.util.Map<String,Object>> rows=definition.isHistory()
                ?ServiceHistoryResultParser.parse(root.path("rows"),start,end,definition.historyBucketSeconds)
                :ServiceUsageResultParser.parse(root.path("rows"),definition.allowsNumericId());
            LOG.info("event={} platform={} rows={} window_start={} window_end={}",
                    definition.isHistory()?"bigquery_service_history":"bigquery_service_usage",definition.platform,rows.size(),start,end);
            return rows;
        }catch(Exception failure){throw new IllegalStateException("BigQuery service usage failed",failure);}
    }

    public synchronized List<java.util.Map<String,Object>> collectServiceLifecycle(Instant start,Instant end,
            ae.sharjah.digital.observability.domain.ServiceLifecycleDefinition lifecycle) {
        try{
            validate();
            if(!start.isBefore(end)||end.isAfter(latestAvailableEnd())||java.time.Duration.between(start,end).compareTo(java.time.Duration.ofDays(7))>0)
                throw new IllegalArgumentException("Invalid lifecycle window");
            JsonNode root=executeQuery(start,end,-5,null,null,lifecycle);
            List<java.util.Map<String,Object>> rows=lifecycle.sessionJourney
                    ?ServiceSessionResultParser.parse(root.path("rows"),lifecycle.allowsNumericId(),lifecycle.followupMinutes)
                    :ServiceLifecycleResultParser.parse(root.path("rows"),lifecycle.allowsNumericId(),lifecycle.followupMinutes);
            LOG.info("event={} platform={} rows={} followup_minutes={} window_start={} window_end={}",
                    lifecycle.sessionJourney?"bigquery_service_session_journey":"bigquery_service_lifecycle",lifecycle.platform,rows.size(),lifecycle.followupMinutes,start,end);
            return rows;
        }catch(Exception failure){throw new IllegalStateException("BigQuery service lifecycle failed",failure);}
    }

    private JsonNode executeQuery(Instant start, Instant end, int bucketSeconds) throws Exception {
        return executeQuery(start,end,bucketSeconds,null);
    }

    private JsonNode executeQuery(Instant start, Instant end, int bucketSeconds,
            ae.sharjah.digital.observability.domain.JourneyDefinition definition) throws Exception {
        return executeQuery(start,end,bucketSeconds,definition,null);
    }

    private JsonNode executeQuery(Instant start, Instant end, int bucketSeconds,
            ae.sharjah.digital.observability.domain.JourneyDefinition definition,
            ae.sharjah.digital.observability.domain.ServiceUsageDefinition usage) throws Exception {
        return executeQuery(start,end,bucketSeconds,definition,usage,null);
    }

    private JsonNode executeQuery(Instant start, Instant end, int bucketSeconds,
            ae.sharjah.digital.observability.domain.JourneyDefinition definition,
            ae.sharjah.digital.observability.domain.ServiceUsageDefinition usage,
            ae.sharjah.digital.observability.domain.ServiceLifecycleDefinition lifecycle) throws Exception {
        String reportKind=lifecycle!=null?(lifecycle.sessionJourney?"SERVICE_SESSION_JOURNEY":"SERVICE_LIFECYCLE"):usage!=null?(usage.isHistory()?"SERVICE_HISTORY":"SERVICE_USAGE"):definition!=null?"JOURNEY":bucketSeconds==-3?"SCREEN_FLOW":bucketSeconds==-1?"EXPLORER":bucketSeconds>0?"HISTORY":"AGGREGATE";
        BigQueryReadRetry reads=new BigQueryReadRetry(http);
        long started=System.nanoTime();
        String phase="AUTHENTICATION";
        int tableCount=0;
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setBearerAuth(credentials().getAccessToken().getTokenValue());
            headers.setContentType(MediaType.APPLICATION_JSON);
            phase="EXPORT_TABLE_LOOKUP";
            List<String> tables = new BigQueryExportTableResolver(reads, project, dataset)
                    .resolve(start, end, zone, headers);
            tableCount=tables.size();
            phase="QUERY_BUILD";
            ObjectNode request = json.createObjectNode();
            request.put("query", lifecycle != null ? (lifecycle.sessionJourney ? BigQueryServiceSessionSql.sql(tables) : BigQueryServiceLifecycleSql.sql(tables)) : usage != null ? (usage.isHistory()?BigQueryServiceUsageSql.historySql(tables):BigQueryServiceUsageSql.sql(tables)) : definition != null ? journeySql(tables,definition) : bucketSeconds == -3 ? screenFlowSql(tables) : bucketSeconds == -1 ? explorerSql(tables) : bucketSeconds == 0 ? sql(tables) : historySql(tables));
            request.put("useLegacySql", false);
            request.put("location", location);
            request.put("maximumBytesBilled", Long.toString(maximumBytes));
            request.put("timeoutMs", 10000);
            request.put("jobTimeoutMs", Long.toString(Math.max(10000L,Math.min(180000L,jobTimeoutMillis))));
            request.put("parameterMode", "NAMED");
            request.putArray("queryParameters")
                .add(param("web", "STRING", web)).add(param("android", "STRING", android))
                .add(param("ios", "STRING", ios))
                .add(param("start", "TIMESTAMP", start.toString()))
                .add(param("end", "TIMESTAMP", end.toString()));
            if (bucketSeconds >= 0) request.withArray("queryParameters").add(param("home_screen", "STRING", homeScreen));
            if (bucketSeconds > 0) request.withArray("queryParameters").add(param("bucket_us", "INT64", Long.toString(bucketSeconds * 1000000L)));
            if(definition!=null){
                request.withArray("queryParameters").add(param("journey_platform","STRING",definition.platform))
                    .add(param("followup_us","INT64",Long.toString(definition.followupMinutes*60000000L)));
                for(int i=0;i<definition.stages.size();i++){
                    String[] stage=definition.stages.get(i).split(":",2);
                    request.withArray("queryParameters").add(param("kind"+i,"STRING",stage[0])).add(param("label"+i,"STRING",stage[1]));
                }
            }
            if(usage!=null)request.withArray("queryParameters")
                .add(param("service_platform","STRING",usage.platform)).add(param("service_event","STRING",usage.event))
                .add(param("service_key","STRING",usage.key))
                .add(param("allow_numeric_id","BOOL",Boolean.toString(usage.allowsNumericId())));
            if(usage!=null&&usage.isHistory())request.withArray("queryParameters")
                .add(param("service_identifier","STRING",usage.historyIdentifier))
                .add(param("service_bucket_us","INT64",Long.toString(usage.historyBucketSeconds*1000000L)));
            if(lifecycle!=null)request.withArray("queryParameters")
                .add(param("service_platform","STRING",lifecycle.platform))
                .add(param("start_event","STRING",lifecycle.startEvent)).add(param("outcome_event","STRING",lifecycle.outcomeEvent))
                .add(param("service_key","STRING",lifecycle.serviceKey))
                .add(param("allow_numeric_id","BOOL",Boolean.toString(lifecycle.allowsNumericId())))
                .add(param("followup_us","INT64",Long.toString(lifecycle.followupMinutes*60000000L)));
            if(lifecycle!=null&&!lifecycle.sessionJourney)request.withArray("queryParameters")
                .add(param("correlation_key","STRING",lifecycle.correlationKey)).add(param("result_key","STRING",lifecycle.resultKey))
                .add(param("success_value","STRING",lifecycle.successValue)).add(param("failure_value","STRING",lifecycle.failureValue))
                .add(param("filter_key","STRING",lifecycle.filterKey)).add(param("filter_value","STRING",lifecycle.filterValue));
            phase="QUERY_SUBMISSION";
            String response = http.postForObject("https://bigquery.googleapis.com/bigquery/v2/projects/" + project + "/queries",
                    new HttpEntity<>(request, headers), String.class);
            phase="QUERY_RESULT_POLL";
            JsonNode root = awaitQueryResult(json.readTree(response), headers,reads);
            phase="QUERY_RESULT_VALIDATION";
            if (root.path("errors").size() > 0)
                throw new BigQueryCollectionException(BigQueryFailureDiagnostics.classifyProviderError(root.path("errors")));
            if (!root.path("jobComplete").asBoolean())
                throw new BigQueryCollectionException(BigQueryCollectionException.Category.QUERY_PENDING);
            if (root.hasNonNull("pageToken"))
                throw new BigQueryCollectionException(BigQueryCollectionException.Category.PAGINATED_RESULT);

            LOG.info("event=bigquery_query_usage report_kind={} bytes_processed={} bytes_billed={} cache_hit={} window_start={} window_end={}",
                    reportKind,root.path("totalBytesProcessed").asText("unknown"),root.path("totalBytesBilled").asText("unknown"),
                    root.path("cacheHit").asText("unknown"),start,end);
            return root;
        } catch(Exception failure) {
            LOG.warn("event=bigquery_query_failed report_kind={} phase={} category={} table_count={} read_retry_used={} duration_ms={} window_start={} window_end={}",
                    reportKind,phase,BigQueryFailureDiagnostics.category(failure),tableCount,reads.wasUsed(),
                    java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started),start,end);
            throw failure;
        }
    }

    /** Poll the same query job, never resubmit a potentially billable query. */
    private JsonNode awaitQueryResult(JsonNode result, HttpHeaders headers,BigQueryReadRetry reads) throws Exception {
        if (result.path("jobComplete").asBoolean() || result.path("errors").size() > 0) return result;
        String jobId = result.path("jobReference").path("jobId").asText();
        if (jobId.isEmpty()) return result;
        java.net.URI uri = org.springframework.web.util.UriComponentsBuilder
                .fromHttpUrl("https://bigquery.googleapis.com/bigquery/v2/projects")
                .pathSegment(project, "queries", jobId)
                .queryParam("location", location)
                .queryParam("timeoutMs", 2000)
                .build().encode().toUri();
        for (int attempt = 0; attempt < 4; attempt++) {
            String response = reads.get(uri,headers,"QUERY_RESULT_POLL");
            result = json.readTree(response);
            if (result.path("jobComplete").asBoolean() || result.path("errors").size() > 0) break;
        }
        return result;
    }

    private ObjectNode param(String name, String type, String value) {
        ObjectNode p = json.createObjectNode().put("name", name);
        p.putObject("parameterType").put("type", type);
        p.putObject("parameterValue").put("value", value);
        return p;
    }

    static String sql(String table) {
        return sql(Collections.singletonList(table));
    }

    static String sql(List<String> tables) {
        return scopedSql(tables) + ", " + aggregateSql();
    }

    static String historySql(List<String> tables) {
        return scopedSql(tables) + BigQueryHistorySql.appendMetrics();
    }

    static String screenFlowSql(List<String> tables) {
        if(tables.isEmpty()) throw new IllegalArgumentException("At least one export table is required");
        List<String> selections=new ArrayList<>();
        for(String table:tables) selections.add(scopedSelect(table,false,true));
        return "WITH scoped AS ("+String.join(" UNION ALL ",selections)+")"+BigQueryScreenFlowSql.append();
    }

    static String explorerSql(List<String> tables) {
        if (tables.isEmpty()) throw new IllegalArgumentException("At least one export table is required");
        List<String> selections=new ArrayList<>();
        for(String table:tables) selections.add(scopedSelect(table,true));
        return "WITH scoped AS ("+String.join(" UNION ALL ",selections)+")"+BigQueryExplorerSql.append();
    }

    static String journeySql(List<String> tables,ae.sharjah.digital.observability.domain.JourneyDefinition definition) {
        return scopedSql(tables)+BigQueryJourneySql.append(definition);
    }

    private static String scopedSql(List<String> tables) {
        if (tables.isEmpty()) throw new IllegalArgumentException("At least one export table is required");
        List<String> selections = new ArrayList<>();
        for (String table : tables) selections.add(scopedSelect(table));
        return "WITH scoped AS (" + String.join(" UNION ALL ", selections) + ")";
    }

    private static String scopedSelect(String table) { return scopedSelect(table,false); }

    private static String scopedSelect(String table, boolean explorer) { return scopedSelect(table,explorer,false); }

    private static String scopedSelect(String table, boolean explorer, boolean flow) {
        return "SELECT platform, event_name, user_pseudo_id, event_timestamp, app_info.version AS app_version, "
            + "(SELECT MAX(p.value.string_value) FROM UNNEST(event_params) p WHERE p.key='firebase_screen') screen_name, "
            + "(SELECT MAX(p.value.string_value) FROM UNNEST(event_params) p WHERE p.key='firebase_screen_class') screen_class, "
            + "(SELECT MAX(NULLIF(TRIM(p.value.string_value),'')) FROM UNNEST(event_params) p WHERE p.key='transaction_id') transaction_id, "
            + "(SELECT MAX(p.value.int_value) FROM UNNEST(event_params) p WHERE p.key='ga_session_id') session_id, "
            + "(SELECT MAX(LOWER(p.value.string_value)) FROM UNNEST(event_params) p WHERE p.key='action_result') action_result "
            + (explorer ? ", ARRAY(SELECT DISTINCT p.key FROM UNNEST(event_params) p) AS parameter_keys " : "")
            + (flow ? ", (SELECT MAX(p.value.int_value) FROM UNNEST(event_params) p WHERE p.key='engagement_time_msec') AS engagement_ms " : "")
            + "FROM `" + table + "` WHERE event_timestamp >= UNIX_MICROS(@start) AND event_timestamp < UNIX_MICROS(@end) "
            + "AND ((platform='WEB' AND stream_id=@web) OR (platform='ANDROID' AND stream_id=@android) OR (platform='IOS' AND stream_id=@ios)) "
            + "AND NOT EXISTS (SELECT 1 FROM UNNEST(event_params) p WHERE p.key IN ('environment','environment_std') "
            + "AND p.value.string_value IS NOT NULL AND LOWER(TRIM(p.value.string_value)) NOT IN ('prd','production'))";
    }

    private static String aggregateSql() {
        return "a AS (SELECT platform, COUNT(*) events, COUNT(DISTINCT user_pseudo_id) observed_users, "
            + "COUNT(DISTINCT IF(user_pseudo_id IS NOT NULL AND session_id IS NOT NULL, CONCAT(user_pseudo_id,':',CAST(session_id AS STRING)),NULL)) observed_sessions, "
            + "COUNTIF(event_name='session_start') session_starts, COUNTIF(event_name='screen_view') screen_views, "
            + "COUNTIF(event_name='screen_view' AND NULLIF(TRIM(screen_name),'') IS NULL) missing_screen_name, "
            + "COUNTIF(user_pseudo_id IS NULL OR session_id IS NULL) missing_session_key, "
            + "COUNTIF(event_name='session_start' AND (user_pseudo_id IS NULL OR session_id IS NULL)) missing_start_key, "
            + "COUNTIF(event_name IN ('payment_initiated','purchase') AND (user_pseudo_id IS NULL OR transaction_id IS NULL)) missing_payment_key, "
            + "COUNTIF(event_name IN ('application_action','application_initiate_action')) workflow_total, "
            + "COUNTIF(event_name IN ('application_action','application_initiate_action') AND (action_result IS NULL OR action_result NOT IN ('success','failed'))) unclassified_workflow, "
            + "COUNTIF(event_name='page_view') page_views, COUNTIF(event_name='service_card_click') service_clicks, "
            + "COUNTIF(event_name='payment_initiated') payment_initiations, COUNTIF(event_name='purchase') purchase_events, "
            + "COUNTIF(event_name IN ('payment_failed','payment_fail')) payment_failure_events, "
            + "COUNTIF(event_name='application_action' AND action_result='success') workflow_success_events, "
            + "COUNTIF(event_name='application_action' AND action_result='failed') workflow_failure_events, "
            + "COUNTIF(event_name='application_initiate_action' AND action_result='success') workflow_initiation_success_events, "
            + "COUNTIF(event_name='application_initiate_action' AND action_result='failed') workflow_initiation_failure_events "
            + "FROM scoped GROUP BY platform), base_metrics AS ("
            + "SELECT platform, m.metric_name, CAST(m.metric_value AS FLOAT64) AS metric_value FROM a, UNNEST(["
            + "STRUCT('observed_events' AS metric_name, events AS metric_value), STRUCT('observed_users',observed_users), "
            + "STRUCT('observed_sessions',observed_sessions), STRUCT('session_start_events',session_starts), "
            + "STRUCT('quality_missing_session_key_events',missing_session_key), STRUCT('quality_missing_start_key_events',missing_start_key), STRUCT('quality_missing_screen_name_events',missing_screen_name), "
            + "STRUCT('quality_missing_payment_key_events',missing_payment_key), STRUCT('quality_unclassified_workflow_events',unclassified_workflow), STRUCT('workflow_total_events',workflow_total), "
            + "STRUCT('screen_view_events',screen_views), STRUCT('page_view_events',page_views), STRUCT('service_click_events',service_clicks), "
            + "STRUCT('payment_initiated_events',payment_initiations), STRUCT('purchase_events',purchase_events), "
            + "STRUCT('payment_failure_events',payment_failure_events), STRUCT('workflow_success_events',workflow_success_events), "
            + "STRUCT('workflow_failure_events',workflow_failure_events), STRUCT('workflow_initiation_success_events',workflow_initiation_success_events), "
            + "STRUCT('workflow_initiation_failure_events',workflow_initiation_failure_events)]) m "
            + "WHERE m.metric_name IN ('observed_events','observed_users','observed_sessions','session_start_events') "
            + "OR (platform IN ('ANDROID','IOS') AND m.metric_name IN ('screen_view_events','service_click_events','payment_initiated_events','quality_missing_screen_name_events')) "
            + "OR (platform='IOS' AND m.metric_name IN ('purchase_events','payment_failure_events')) "
            + "OR m.metric_name IN ('quality_missing_session_key_events','quality_missing_start_key_events') "
            + "OR (platform='IOS' AND m.metric_name='quality_missing_payment_key_events') "
            + "OR (platform='WEB' AND (m.metric_name='page_view_events' OR m.metric_name='quality_unclassified_workflow_events' OR STARTS_WITH(m.metric_name,'workflow_')))) "
            + BigQueryPerformanceSql.appendMetrics();
    }
}
