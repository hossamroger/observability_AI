package ae.sharjah.digital.observability.service;

import ae.sharjah.digital.observability.persistence.MetricSnapshotRepository;
import ae.sharjah.digital.observability.persistence.CollectionExecutionLogRepository;
import java.util.Collections;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OverviewReadServiceTest {
    @Test void reusesOnlyRecentSuccessfulReadForSameScope() {
        MetricSnapshotRepository metrics=mock(MetricSnapshotRepository.class);
        CollectionExecutionLogRepository logs=mock(CollectionExecutionLogRepository.class);
        when(metrics.findLatestPerMetric(false,false)).thenReturn(Collections.emptyList());
        when(logs.findLatestSourceOutcomes()).thenReturn(Collections.emptyList());
        OverviewReadService service=new OverviewReadService(metrics,logs,mock(DataSource.class),false);
        assertSame(service.read(false),service.read(false));
        verify(metrics,times(1)).findLatestPerMetric(false,false);
        verify(logs,times(1)).findLatestSourceOutcomes();
    }
    @Test void rejectsConcurrentReadRatherThanTakingAnotherDatabaseConnection() throws Exception {
        MetricSnapshotRepository metrics=mock(MetricSnapshotRepository.class);
        CollectionExecutionLogRepository logs=mock(CollectionExecutionLogRepository.class);
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        when(metrics.findLatestPerMetric(false,false)).thenAnswer(invocation->{
            entered.countDown();
            if(!release.await(5,TimeUnit.SECONDS))throw new IllegalStateException("Test timeout");
            return Collections.emptyList();
        });
        when(logs.findLatestSourceOutcomes()).thenReturn(Collections.emptyList());
        OverviewReadService service=new OverviewReadService(metrics,logs,mock(DataSource.class),false);
        ExecutorService executor=Executors.newSingleThreadExecutor();
        Future<?> first=executor.submit(()->service.read(false));
        try{
            assertTrue(entered.await(5,TimeUnit.SECONDS));
            assertThrows(ResponseStatusException.class,()->service.read(false));
            assertThrows(ResponseStatusException.class,()->service.read(true));
            release.countDown();first.get(5,TimeUnit.SECONDS);
            verify(metrics,times(1)).findLatestPerMetric(false,false);
            verify(metrics,never()).findLatestPerMetric(false,true);
        }finally{release.countDown();executor.shutdownNow();}
    }
}
