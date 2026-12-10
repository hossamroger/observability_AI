package ae.sharjah.digital.observability.api;

import ae.sharjah.digital.observability.domain.MetricObservation;
import ae.sharjah.digital.observability.persistence.MetricSnapshotRepository;
import ae.sharjah.digital.observability.service.LiveUpdatePublisher;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/v1")
public class DashboardController {
    private final MetricSnapshotRepository snapshots;
    private final LiveUpdatePublisher updates;
    private final ae.sharjah.digital.observability.persistence.CollectionExecutionLogRepository executionLogs;
    private final boolean demoMode;
    @org.springframework.beans.factory.annotation.Autowired
    private ae.sharjah.digital.observability.service.ApplicationRangeService applicationRanges;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private ae.sharjah.digital.observability.service.MetricCollectionScheduler collector;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private ae.sharjah.digital.observability.connector.Ga4RealtimeConnector ga4;
    @org.springframework.beans.factory.annotation.Autowired
    private ae.sharjah.digital.observability.service.OverviewReadService overviewReads;

    public DashboardController(MetricSnapshotRepository snapshots,
            LiveUpdatePublisher updates,
            ae.sharjah.digital.observability.persistence.CollectionExecutionLogRepository executionLogs,
            @Value("${monitoring.demo.enabled:false}") boolean demoMode) {
        this.snapshots = snapshots;
        this.updates = updates;
        this.executionLogs = executionLogs;
        this.demoMode = demoMode;
    }

    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private ae.sharjah.digital.observability.connector.DynatraceMetricConnector dynatrace;

    @org.springframework.web.bind.annotation.ExceptionHandler(ae.sharjah.digital.observability.service.AnalyticsReportException.class)
    public org.springframework.http.ResponseEntity<Map<String,Object>> analyticsError(
            ae.sharjah.digital.observability.service.AnalyticsReportException failure) {
        Map<String,Object> body=new LinkedHashMap<>();
        body.put("code",failure.code);
        if(failure.reportId!=null)body.put("reportId",failure.reportId);
        org.springframework.http.ResponseEntity.BodyBuilder response=org.springframework.http.ResponseEntity.status(failure.getStatus());
        if(failure.retryAfterSeconds!=null){
            body.put("retryAfterSeconds",failure.retryAfterSeconds);
            response.header("Retry-After",Long.toString(failure.retryAfterSeconds));
        }
        return response.body(body);
    }

    @GetMapping("/rum-discovery")
    public Map<String,Object> rumDiscovery() {
        if(demoMode||dynatrace==null)
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
        return dynatrace.discoverRum();
    }

    @GetMapping("/rum-dashboard")
    public Map<String,Object> rumDashboard(@org.springframework.web.bind.annotation.RequestParam String platform,
            @org.springframework.web.bind.annotation.RequestParam String application,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue="30") int minutes){
        if(demoMode||dynatrace==null)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
        return dynatrace.collectRumDashboard(platform,application,minutes);
    }
    @GetMapping("/rum-descriptor")
    public com.fasterxml.jackson.databind.JsonNode rumDescriptor(@org.springframework.web.bind.annotation.RequestParam String metric){
        if(demoMode||dynatrace==null)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
        return dynatrace.rumDescriptor(metric);
    }
    @org.springframework.web.bind.annotation.PostMapping("/rum-scoped-window")
    public Map<String,Object> scopedRum(@org.springframework.web.bind.annotation.RequestBody RumSelection request){
        if(demoMode||dynatrace==null)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
        if(request==null)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST);
        return dynatrace.collectScopedRum(request.platform,request.minutes,request.application,request.metric,request.aggregation,request.osKey,request.osValue);
    }
    public static final class RumSelection {
        public String platform,application,metric,aggregation,osKey,osValue;
        public int minutes;
    }
    @GetMapping("/rum-window")
    public Map<String,Object> rumWindow(@org.springframework.web.bind.annotation.RequestParam String platform,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue="30") int minutes) {
        if(!platform.matches("WEB|ANDROID|IOS")||!java.util.Arrays.asList(5,15,30,60).contains(minutes))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST);
        if(demoMode||dynatrace==null)
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
        return dynatrace.collectRumWindow(platform,minutes);
    }

    @GetMapping("/service-window")
    public List<MetricObservation> serviceWindow(@org.springframework.web.bind.annotation.RequestParam(defaultValue="5") int minutes) {
        if (minutes != 5 && minutes != 15 && minutes != 30 && minutes != 60)
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST);
        if (demoMode || dynatrace == null) return java.util.Collections.emptyList();
        return dynatrace.collectWindow(minutes);
    }

    @GetMapping("/service-history")
    public List<MetricObservation> serviceHistory(
            @org.springframework.web.bind.annotation.RequestParam String serviceId,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue="60") int minutes) {
        if (!serviceId.matches("SERVICE-[A-Fa-f0-9]{16}") || (minutes != 60 && minutes != 360 && minutes != 1440))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST);
        Instant end = Instant.now();
        return snapshots.findServiceHistory(serviceId, end.minusSeconds(minutes * 60L), end, demoMode);
    }

    @GetMapping("/overview")
    public Map<String, Object> overview(@org.springframework.web.bind.annotation.RequestParam(defaultValue="true") boolean includeServiceMetrics) {
        ae.sharjah.digital.observability.service.OverviewReadService.Snapshot snapshot=overviewReads.read(includeServiceMetrics);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("dataMode", demoMode ? "DEMO" : "LIVE");
        response.put("generatedAtUtc", Instant.now().toString());
        response.put("metrics", snapshot.metrics);
        response.put("snapshotReadAtUtc",snapshot.readAt.toString());
        response.put("collectionSchedules",collector==null||demoMode?java.util.Collections.emptyList():collector.status());
        if(!demoMode&&ga4!=null&&!ga4.quotaSnapshot().isEmpty()) response.put("ga4Quota",ga4.quotaSnapshot());
        response.put("sourceOutcomes", snapshot.outcomes);
        return response;
    }

    @org.springframework.web.bind.annotation.PostMapping("/application-range")
    public Map<String, Object> applicationRange(
            @org.springframework.web.bind.annotation.RequestParam(required=false) Integer minutes,
            @org.springframework.web.bind.annotation.RequestParam(required=false) String from,
            @org.springframework.web.bind.annotation.RequestParam(required=false) String to) {
        return applicationRanges.report(minutes, from, to);
    }

    @org.springframework.web.bind.annotation.PostMapping("/application-source-history")
    public Map<String, Object> applicationSourceHistory(
            @org.springframework.web.bind.annotation.RequestParam(defaultValue="360") int minutes) {
        return applicationRanges.history(minutes);
    }

    @org.springframework.web.bind.annotation.PostMapping("/application-explorer")
    public Map<String,Object> applicationExplorer(
            @org.springframework.web.bind.annotation.RequestParam(required=false) Integer minutes,
            @org.springframework.web.bind.annotation.RequestParam(required=false) String from,
            @org.springframework.web.bind.annotation.RequestParam(required=false) String to) {
        return applicationRanges.explorer(minutes,from,to);
    }

    @org.springframework.web.bind.annotation.PostMapping("/application-screen-flow")
    public Map<String,Object> applicationScreenFlow(
            @org.springframework.web.bind.annotation.RequestParam(required=false) Integer minutes,
            @org.springframework.web.bind.annotation.RequestParam(required=false) String from,
            @org.springframework.web.bind.annotation.RequestParam(required=false) String to) {
        return applicationRanges.screenFlow(minutes,from,to);
    }

    @org.springframework.web.bind.annotation.PostMapping("/application-service-usage-history")
    public Map<String,Object> applicationServiceUsageHistory(@org.springframework.web.bind.annotation.RequestBody ServiceHistoryRequest request){
        if(request==null)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST);
        return applicationRanges.serviceUsageHistory(request.platform,request.event,request.key,request.identifier,request.from,request.to);
    }
    public static final class ServiceHistoryRequest {
        public String platform,event,key,identifier,from,to;
    }

    @org.springframework.web.bind.annotation.PostMapping("/application-service-usage")
    public Map<String,Object> applicationServiceUsage(@org.springframework.web.bind.annotation.RequestBody ServiceUsageRequest request) {
        if(request==null)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST);
        return applicationRanges.serviceUsage(request.platform,request.event,request.key,request.from,request.to);
    }
    public static final class ServiceUsageRequest {
        public String platform,event,key,from,to;
    }

    @org.springframework.web.bind.annotation.PostMapping("/application-service-session-journey")
    public Map<String,Object> applicationServiceSessionJourney(@org.springframework.web.bind.annotation.RequestBody ServiceSessionRequest request){
        if(request==null)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST);
        return applicationRanges.serviceSessionJourney(request.from,request.to,request.platform,request.startEvent,request.outcomeEvent,request.serviceKey,request.followupMinutes);
    }
    public static final class ServiceSessionRequest {
        public String from,to,platform,startEvent,outcomeEvent,serviceKey;
        public int followupMinutes;
    }

    @org.springframework.web.bind.annotation.PostMapping("/application-service-lifecycle")
    public Map<String,Object> applicationServiceLifecycle(@org.springframework.web.bind.annotation.RequestBody ServiceLifecycleRequest request) {
        if(request==null||!request.confirmed)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST);
        return applicationRanges.serviceLifecycle(request.from,request.to,request.platform,request.startEvent,request.outcomeEvent,request.serviceKey,
                request.correlationKey,request.resultKey,request.successValue,request.failureValue,request.filterKey,request.filterValue,request.followupMinutes);
    }
    public static final class ServiceLifecycleRequest {
        public String from,to,platform,startEvent,outcomeEvent,serviceKey,correlationKey,resultKey,successValue,failureValue,filterKey,filterValue;
        public int followupMinutes;
        public boolean confirmed;
    }

    @org.springframework.web.bind.annotation.PostMapping("/application-journey")
    public Map<String,Object> applicationJourney(
            @org.springframework.web.bind.annotation.RequestBody JourneyRequest request) {
        if(request==null) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST);
        return applicationRanges.journey(request.platform,request.correlation,request.followupMinutes,request.stages,request.from,request.to);
    }

    public static final class JourneyRequest {
        public String platform,correlation,from,to;
        public int followupMinutes;
        public List<String> stages;
    }

    @GetMapping("/application-history")
    public List<MetricObservation> applicationHistory(
            @org.springframework.web.bind.annotation.RequestParam String platform,
            @org.springframework.web.bind.annotation.RequestParam String metric,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue="360") int minutes) {
        if (!platform.matches("WEB|ANDROID|IOS") || !java.util.Arrays.asList(60, 360, 1440).contains(minutes)
                || !java.util.Arrays.asList("observed_sessions", "observed_events", "session_to_home_p95_ms",
                    "session_to_first_screen_p95_ms", "session_to_home_samples", "session_start_eligible_sessions",
                    "payment_initiated_events", "purchase_events", "payment_failure_events", "workflow_total_events").contains(metric))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST);
        Instant end = Instant.now();
        return snapshots.findApplicationHistory(platform, metric, end.minusSeconds(minutes * 60L), end, demoMode);
    }

    @GetMapping(value="/stream", produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream() { return updates.subscribe(); }
}
