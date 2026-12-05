package ae.sharjah.digital.observability.service;

import ae.sharjah.digital.observability.domain.MetricObservation;
import ae.sharjah.digital.observability.persistence.MetricSnapshotRepository;
import ae.sharjah.digital.observability.persistence.CollectionExecutionLogRepository;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Collections;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Bound concurrent DB reads; short-lived successful snapshots only. */
@Service
public class OverviewReadService {
    private static final Logger LOG=LoggerFactory.getLogger(OverviewReadService.class);
    private final MetricSnapshotRepository snapshots;
    private final CollectionExecutionLogRepository logs;
    private final DataSource dataSource;
    private final boolean demo;
    private final Slot application=new Slot(), all=new Slot();
    private final ReentrantLock readLock=new ReentrantLock();

    public OverviewReadService(MetricSnapshotRepository snapshots,CollectionExecutionLogRepository logs,
            DataSource dataSource,@Value("${monitoring.demo.enabled:false}") boolean demo) {
        this.snapshots=snapshots;this.logs=logs;this.dataSource=dataSource;this.demo=demo;
    }

    public Snapshot read(boolean includeServices) {
        Slot slot=includeServices?all:application;
        Snapshot cached=slot.value;
        if(fresh(cached))return cached;
        if(!readLock.tryLock())throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Overview read in progress");
        long start=System.nanoTime();
        try {
            cached=slot.value;
            if(fresh(cached))return cached;
            List<MetricObservation> metrics=snapshots.findLatestPerMetric(demo,includeServices);
            List<Map<String,Object>> outcomes=demo?Collections.emptyList():logs.findLatestSourceOutcomes();
            Snapshot result=new Snapshot(metrics,outcomes,Instant.now(),System.nanoTime());
            slot.value=result;
            long elapsed=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);
            if(elapsed>2000)logPool("overview_read_slow",elapsed,"NONE");
            return result;
        }catch(RuntimeException failure){
            logPool("overview_read_failed",TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start),failure.getClass().getSimpleName());
            throw failure;
        }finally{readLock.unlock();}
    }
    private boolean fresh(Snapshot snapshot){
        return snapshot!=null&&System.nanoTime()-snapshot.createdNanos<TimeUnit.SECONDS.toNanos(5);
    }
    private void logPool(String event,long elapsed,String category){
        if(dataSource instanceof HikariDataSource){
            HikariPoolMXBean pool=((HikariDataSource)dataSource).getHikariPoolMXBean();
            if(pool!=null){
                LOG.warn("event={} duration_ms={} category={} db_active={} db_idle={} db_total={} db_pending={}",
                        event,elapsed,category,pool.getActiveConnections(),pool.getIdleConnections(),pool.getTotalConnections(),pool.getThreadsAwaitingConnection());
                return;
            }
        }
        LOG.warn("event={} duration_ms={} category={}",event,elapsed,category);
    }
    private static final class Slot {volatile Snapshot value;}
    public static final class Snapshot {
        public final List<MetricObservation> metrics;
        public final List<Map<String,Object>> outcomes;
        public final Instant readAt;
        private final long createdNanos;
        Snapshot(List<MetricObservation> metrics,List<Map<String,Object>> outcomes,Instant readAt,long createdNanos){
            this.metrics=metrics;this.outcomes=outcomes;this.readAt=readAt;this.createdNanos=createdNanos;
        }
    }
}
