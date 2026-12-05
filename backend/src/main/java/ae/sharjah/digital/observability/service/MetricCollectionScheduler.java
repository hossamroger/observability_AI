package ae.sharjah.digital.observability.service;

import ae.sharjah.digital.observability.connector.MonitoringConnector;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Independent source dispatch. Run one collector replica until a distributed lease is implemented. */
@Component
@ConditionalOnProperty(name="monitoring.collector.enabled", havingValue="true")
public class MetricCollectionScheduler {
    private static final Logger LOG = LoggerFactory.getLogger(MetricCollectionScheduler.class);
    private final MetricCollectionService collection;
    private final TaskExecutor executor;
    private final Map<MonitoringConnector, SourceSchedule> schedules = new LinkedHashMap<>();

    public MetricCollectionScheduler(MetricCollectionService collection, List<MonitoringConnector> connectors,
            @Qualifier("monitoringCollectionExecutor") TaskExecutor executor,
            @Value("${monitoring.collection.interval-ms:30000}") long intervalMillis) {
        this.collection = collection;
        this.executor = executor;
        java.util.Set<String> sourceNames = new java.util.HashSet<>();
        for (MonitoringConnector connector : connectors) {
            if (!sourceNames.add(connector.sourceName())) throw new IllegalStateException("Duplicate monitoring source");
            schedules.put(connector, new SourceSchedule(Math.max(1000L, Math.max(intervalMillis, connector.minimumIntervalMillis())), !"BIGQUERY".equals(connector.sourceName())));
        }
    }

    @Scheduled(fixedDelayString="${monitoring.collection.dispatch-interval-ms:1000}", initialDelay=3000)
    public void pollSources() {
        schedules.forEach((connector, schedule) -> {
            if (!schedule.tryAcquire(System.nanoTime())) return;
            try {
                executor.execute(() -> {
                    long retryAfterMillis = MetricCollectionService.OTHER_FAILURE;
                    try { retryAfterMillis = collection.collectSource(connector); }
                    finally {
                        boolean recovering = schedule.hasFailures();
                        long delayMillis = schedule.complete(System.nanoTime(), retryAfterMillis);
                        if (retryAfterMillis == MetricCollectionService.SUCCESS && recovering)
                            LOG.info("event=collection_recovered source={}", connector.sourceName());
                        if (retryAfterMillis < MetricCollectionService.SUCCESS)
                            LOG.warn("event=collection_failure_backoff source={} state={} next_attempt_delay_ms={}", connector.sourceName(),schedule.state(),delayMillis);
                        if (retryAfterMillis >= 0) LOG.warn("event=collection_rate_limit_backoff source={} next_attempt_delay_ms={} retry_after_ms={}",
                                connector.sourceName(), delayMillis, retryAfterMillis);
                    }
                });
            } catch (RuntimeException rejected) {
                schedule.complete(System.nanoTime(), MetricCollectionService.OTHER_FAILURE);
                LOG.warn("event=collection_dispatch_rejected source={} category={}", connector.sourceName(), rejected.getClass().getSimpleName());
            }
        });
    }

    public List<Map<String,Object>> status() {
        List<Map<String,Object>> result=new java.util.ArrayList<>();
        schedules.forEach((connector,schedule)->{
            Map<String,Object> row=schedule.snapshot(System.nanoTime(),java.time.Instant.now());
            row.put("sourceSystem",connector.sourceName());result.add(row);
        });
        return result;
    }

    /** Source-local circuit: one probe after cooldown; never sleeps a worker. */
    static final class SourceSchedule {
        private final long delayNanos;
        private final boolean earlyRetry;
        private boolean running,attempted;
        private long completedAt,nextDelayNanos;
        private int consecutiveRateLimits, consecutiveFailures;
        private java.time.Instant lastSuccess;
        private String state="AWAITING";

        SourceSchedule(long delayMillis) { this(delayMillis,true); }
        SourceSchedule(long delayMillis,boolean earlyRetry) {
            this.delayNanos=TimeUnit.MILLISECONDS.toNanos(delayMillis);this.earlyRetry=earlyRetry;
        }

        synchronized boolean tryAcquire(long now) {
            if(running||(attempted&&now-completedAt<nextDelayNanos))return false;
            running=true;return true;
        }
        synchronized boolean hasFailures(){return consecutiveFailures>0||consecutiveRateLimits>0;}
        synchronized String state(){return state;}
        synchronized void complete(long now){complete(now,MetricCollectionService.SUCCESS);}
        synchronized long complete(long now,long result){
            long normal=TimeUnit.NANOSECONDS.toMillis(delayNanos), delay=normal;
            if(result>=0){
                consecutiveRateLimits=Math.min(6,consecutiveRateLimits+1);
                consecutiveFailures=Math.min(10,consecutiveFailures+1);
                delay=Math.max(normal,Math.max(result,Math.min(3600000L,120000L*(1L<<(consecutiveRateLimits-1)))));
                state="RATE_LIMIT_BACKOFF";
            }else{
                consecutiveRateLimits=0;
                if(result==MetricCollectionService.SUCCESS){
                    consecutiveFailures=0;lastSuccess=java.time.Instant.now();state="SCHEDULED";
                }else{
                    consecutiveFailures=Math.min(10,consecutiveFailures+1);
                    if(consecutiveFailures>=3){
                        delay=Math.max(normal,Math.min(1800000L,Math.max(30000L,normal)*(1L<<Math.min(4,consecutiveFailures-2))));
                        state="CIRCUIT_OPEN";
                    }else if(result==MetricCollectionService.TRANSIENT_FAILURE&&earlyRetry&&consecutiveFailures==1){
                        delay=Math.min(normal,10000L);state="RETRY_SCHEDULED";
                    }else state="DEGRADED";
                }
            }
            nextDelayNanos=TimeUnit.MILLISECONDS.toNanos(delay);
            completedAt=now;attempted=true;running=false;
            return TimeUnit.NANOSECONDS.toMillis(nextDelayNanos);
        }
        synchronized Map<String,Object> snapshot(long now,java.time.Instant wallClock){
            Map<String,Object> row=new LinkedHashMap<>();
            row.put("state",running?(hasFailures()?"RECOVERY_PROBE":"COLLECTING"):state);
            row.put("intervalMs",TimeUnit.NANOSECONDS.toMillis(delayNanos));
            row.put("consecutiveFailures",consecutiveFailures);
            row.put("lastSuccessfulAtUtc",lastSuccess==null?null:lastSuccess.toString());
            long remaining=attempted?Math.max(0L,nextDelayNanos-(now-completedAt)):0L;
            row.put("nextAttemptAtUtc",running?null:wallClock.plusMillis(TimeUnit.NANOSECONDS.toMillis(remaining)).toString());
            return row;
        }
    }
}
