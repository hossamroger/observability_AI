package ae.sharjah.digital.observability.service;

import ae.sharjah.digital.observability.connector.BigQueryGa4Connector;
import ae.sharjah.digital.observability.domain.CollectionBatch;
import ae.sharjah.digital.observability.domain.JourneyDefinition;
import ae.sharjah.digital.observability.domain.MetricObservation;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Explicit, bounded reporting requests. Never persist these as scheduled rolling snapshots. */
@Service
public class ApplicationRangeService {
    private final ObjectProvider<BigQueryGa4Connector> connectors;
    private final boolean enabled;
    private final long cooldownNanos;
    private final Map<String, CachedRange> cache = new LinkedHashMap<>(16, 0.75f, true);
    private boolean running;
    private long lastStarted;
    private boolean attempted;

    public ApplicationRangeService(ObjectProvider<BigQueryGa4Connector> connectors,
            @Value("${monitoring.bigquery.on-demand-enabled:false}") boolean enabled,
            @Value("${monitoring.bigquery.on-demand-cooldown-seconds:60}") long cooldownSeconds) {
        this.connectors = connectors;
        this.enabled = enabled;
        this.cooldownNanos = TimeUnit.SECONDS.toNanos(Math.max(60, cooldownSeconds));
    }

    public Map<String, Object> report(Integer minutes, String from, String to) {
        BigQueryGa4Connector connector = connectors.getIfAvailable();
        if (!enabled || connector == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "On-demand analytics disabled");
        Instant latest = connector.latestAvailableEnd();
        Instant[] window = resolveWindow(minutes, from, to, latest);
        return runReport(connector, window, 0);
    }

    public Map<String, Object> history(int minutes) {
        if (!Arrays.asList(60, 360, 1440).contains(minutes))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid history period");
        BigQueryGa4Connector connector = connectors.getIfAvailable();
        if (!enabled || connector == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "On-demand analytics disabled");
        int bucket = minutes == 60 ? 300 : minutes == 360 ? 900 : 3600;
        Instant[] window = resolveWindow(minutes, null, null, connector.latestAvailableEnd());
        return runReport(connector, window, bucket);
    }

    public Map<String,Object> explorer(Integer minutes,String from,String to) {
        BigQueryGa4Connector connector=connectors.getIfAvailable();
        if(!enabled||connector==null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"On-demand analytics disabled");
        return runReport(connector,resolveWindow(minutes,from,to,connector.latestAvailableEnd()),-1);
    }

    public Map<String,Object> screenFlow(Integer minutes,String from,String to) {
        BigQueryGa4Connector connector=connectors.getIfAvailable();
        if(!enabled||connector==null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"On-demand analytics disabled");
        return runReport(connector,resolveWindow(minutes,from,to,connector.latestAvailableEnd()),-3);
    }

    public Map<String,Object> serviceUsageHistory(String platform,String event,String key,String identifier,String from,String to){
        BigQueryGa4Connector connector=connectors.getIfAvailable();
        if(!enabled||connector==null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"On-demand analytics disabled");
        Instant[] window=resolveWindow(null,from,to,connector.latestAvailableEnd());
        if(window[0].getNano()%1000!=0||window[1].getNano()%1000!=0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Window must have microsecond precision or less");
        Duration length=Duration.between(window[0],window[1]);
        int seconds=length.compareTo(Duration.ofHours(6))<=0?300:length.compareTo(Duration.ofDays(1))<=0?900:3600;
        ae.sharjah.digital.observability.domain.ServiceUsageDefinition definition;
        try{definition=ae.sharjah.digital.observability.domain.ServiceUsageDefinition.history(platform,event,key,identifier,seconds);}
        catch(IllegalArgumentException invalid){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid service history definition");}
        return runReport(connector,window,-6,null,definition);
    }

    public Map<String,Object> serviceUsage(String platform,String event,String key,String from,String to) {
        BigQueryGa4Connector connector=connectors.getIfAvailable();
        if(!enabled||connector==null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"On-demand analytics disabled");
        ae.sharjah.digital.observability.domain.ServiceUsageDefinition definition;
        try{definition=new ae.sharjah.digital.observability.domain.ServiceUsageDefinition(platform,event,key);}
        catch(IllegalArgumentException invalid){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid service usage definition");}
        return runReport(connector,resolveWindow(null,from,to,connector.latestAvailableEnd()),-4,null,definition);
    }

    public Map<String,Object> serviceSessionJourney(String from,String to,String platform,String startEvent,String outcomeEvent,String serviceKey,int followupMinutes){
        BigQueryGa4Connector connector=connectors.getIfAvailable();
        if(!enabled||connector==null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"On-demand analytics disabled");
        ae.sharjah.digital.observability.domain.ServiceLifecycleDefinition definition;
        try{definition=ae.sharjah.digital.observability.domain.ServiceLifecycleDefinition.sessionJourney(platform,startEvent,outcomeEvent,serviceKey,followupMinutes);}
        catch(IllegalArgumentException invalid){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid service session journey");}
        Instant[] window=resolveWindow(null,from,to,connector.latestAvailableEnd());
        if(Duration.between(window[0],window[1]).compareTo(Duration.ofMinutes(followupMinutes))<=0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Reporting window must exceed the follow-up duration");
        return runReport(connector,window,-5,null,null,definition);
    }

    public Map<String,Object> serviceLifecycle(String from,String to,String platform,String startEvent,String outcomeEvent,String serviceKey,
            String correlationKey,String resultKey,String successValue,String failureValue,String filterKey,String filterValue,int followupMinutes) {
        BigQueryGa4Connector connector=connectors.getIfAvailable();
        if(!enabled||connector==null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"On-demand analytics disabled");
        ae.sharjah.digital.observability.domain.ServiceLifecycleDefinition definition;
        try{definition=new ae.sharjah.digital.observability.domain.ServiceLifecycleDefinition(platform,startEvent,outcomeEvent,serviceKey,
                correlationKey,resultKey,successValue,failureValue,filterKey,filterValue,followupMinutes);}
        catch(IllegalArgumentException invalid){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid lifecycle definition");}
        Instant[] window=resolveWindow(null,from,to,connector.latestAvailableEnd());
        if(Duration.between(window[0],window[1]).compareTo(Duration.ofMinutes(followupMinutes))<=0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Reporting window must exceed the follow-up duration");
        return runReport(connector,window,-5,null,null,definition);
    }

    public Map<String,Object> journey(String platform,String correlation,int followupMinutes,java.util.List<String> stages,String from,String to) {
        BigQueryGa4Connector connector=connectors.getIfAvailable();
        if(!enabled||connector==null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"On-demand analytics disabled");
        JourneyDefinition definition;
        try {definition=new JourneyDefinition(platform,correlation,followupMinutes,stages);}
        catch(IllegalArgumentException invalid){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid journey definition");}
        Instant[] window=resolveWindow(null,from,to,connector.latestAvailableEnd());
        if(Duration.between(window[0],window[1]).compareTo(Duration.ofMinutes(followupMinutes))<=0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Reporting window must exceed the follow-up duration");
        return runReport(connector,window,-2,definition);
    }

    private Map<String, Object> runReport(BigQueryGa4Connector connector, Instant[] window, int bucketSeconds) {
        return runReport(connector,window,bucketSeconds,null);
    }

    private Map<String, Object> runReport(BigQueryGa4Connector connector, Instant[] window, int bucketSeconds, JourneyDefinition journey) {
        return runReport(connector,window,bucketSeconds,journey,null);
    }

    private Map<String,Object> runReport(BigQueryGa4Connector connector,Instant[] window,int bucketSeconds,JourneyDefinition journey,
            ae.sharjah.digital.observability.domain.ServiceUsageDefinition usage) {
        return runReport(connector,window,bucketSeconds,journey,usage,null);
    }

    private Map<String,Object> runReport(BigQueryGa4Connector connector,Instant[] window,int bucketSeconds,JourneyDefinition journey,
            ae.sharjah.digital.observability.domain.ServiceUsageDefinition usage,
            ae.sharjah.digital.observability.domain.ServiceLifecycleDefinition lifecycle) {
        String key = bucketSeconds + "/" + window[0] + "/" + window[1] + (journey==null?"":"/"+journey.key())+(usage==null?"":"/"+usage.cacheKey())+(lifecycle==null?"":"/"+lifecycle.cacheKey());
        synchronized (this) {
            CachedRange existing = cache.get(key);
            if (existing != null && System.nanoTime() - existing.createdNanos < TimeUnit.MINUTES.toNanos(5)) return existing.response;
            if(running)throw new AnalyticsReportException(HttpStatus.TOO_MANY_REQUESTS,"REPORT_RUNNING",null,null);
            long remaining=cooldownNanos-(System.nanoTime()-lastStarted);
            if(attempted&&remaining>0) {
                long seconds=TimeUnit.NANOSECONDS.toSeconds(remaining-1)+1;
                throw new AnalyticsReportException(HttpStatus.TOO_MANY_REQUESTS,"REPORT_COOLDOWN",null,seconds);
            }
            running = true;
            attempted = true;
            lastStarted = System.nanoTime();
        }
        String reportId=java.util.UUID.randomUUID().toString();
        long started=System.nanoTime();
        try {
            CollectionBatch batch = bucketSeconds < 0 ? null : bucketSeconds == 0 ? connector.collectWindow(window[0], window[1])
                    : connector.collectHistory(window[0], window[1], bucketSeconds);
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("windowStartUtc", window[0].toString());
            response.put("windowEndUtc", window[1].toString());
            response.put("generatedAtUtc", Instant.now().toString());
            if(lifecycle!=null){
                response.put("rows",connector.collectServiceLifecycle(window[0],window[1],lifecycle));
                response.put("platform",lifecycle.platform);response.put("startEvent",lifecycle.startEvent);
                response.put("serviceKey",lifecycle.serviceKey);response.put("outcomeEvent",lifecycle.outcomeEvent);
                response.put("followupMinutes",lifecycle.followupMinutes);response.put("correlation",lifecycle.sessionJourney?"SESSION":"TRANSACTION");
                response.put("generatedAtUtc",Instant.now().toString());
            }else if(usage!=null){
                response.put("rows",connector.collectServiceUsage(window[0],window[1],usage));
                response.put("platform",usage.platform);response.put("event",usage.event);response.put("key",usage.key);
                if(usage.isHistory()){
                    response.put("identifier",usage.historyIdentifier);
                    response.put("bucketSeconds",usage.historyBucketSeconds);
                }
                response.put("generatedAtUtc",Instant.now().toString());
            }else if(journey!=null) {
                response.put("rows",connector.collectJourney(window[0],window[1],journey));
                response.put("platform",journey.platform);
                response.put("correlation",journey.correlation);
                response.put("followupMinutes",journey.followupMinutes);
                response.put("generatedAtUtc",Instant.now().toString());
            } else if(bucketSeconds == -3) {
                response.put("rows",connector.collectScreenFlow(window[0],window[1]));
                response.put("generatedAtUtc",Instant.now().toString());
            } else if(bucketSeconds == -1) {
                response.put("rows", connector.collectExplorer(window[0],window[1]));
                response.put("generatedAtUtc", Instant.now().toString());
            } else {
                response.put("partial", batch.partial);
                response.put("bucketSeconds", bucketSeconds);
                response.put("metrics", batch.observations);
            }
            synchronized (this) {
                cache.put(key, new CachedRange(response));
                while (cache.size() > 10) cache.remove(cache.keySet().iterator().next());
            }
            return response;
        } catch (RuntimeException failure) {
            String category=ae.sharjah.digital.observability.connector.BigQueryFailureDiagnostics.category(failure);
            org.slf4j.LoggerFactory.getLogger(ApplicationRangeService.class).warn(
                "event=application_report_failed report_id={} bucket_seconds={} category={} duration_ms={} window_start={} window_end={}",
                reportId,bucketSeconds,category,TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started),window[0],window[1]);
            // No provider response bodies or exception messages.
            throw new AnalyticsReportException(HttpStatus.BAD_GATEWAY,category,reportId,null);
        } finally {
            synchronized (this) { running = false; }
        }
    }

    static Instant[] resolveWindow(Integer minutes, String from, String to, Instant latest) {
        try {
            Instant start, end;
            if (minutes != null && from == null && to == null) {
                if (!Arrays.asList(5, 15, 30, 60, 360, 1440, 10080).contains(minutes)) throw new IllegalArgumentException();
                end = Instant.ofEpochSecond(Math.floorDiv(latest.getEpochSecond(), 300) * 300);
                start = end.minusSeconds(minutes * 60L);
            } else if (minutes == null && from != null && to != null) {
                start = Instant.parse(from);
                end = Instant.parse(to);
            } else throw new IllegalArgumentException();
            Duration length = Duration.between(start, end);
            if (length.compareTo(Duration.ofMinutes(5)) < 0 || length.compareTo(Duration.ofDays(7)) > 0 || end.isAfter(latest))
                throw new IllegalArgumentException();
            return new Instant[] {start, end};
        } catch (RuntimeException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid analytics window");
        }
    }

    private static final class CachedRange {
        final long createdNanos = System.nanoTime();
        final Map<String, Object> response;
        CachedRange(Map<String, Object> response) { this.response = response; }
    }
}
