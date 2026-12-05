package ae.sharjah.digital.observability.service;

import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MetricCollectionSchedulerTest {
    @Test void slowSourceDoesNotPreventAnotherSourceFromBeingScheduled() {
        MetricCollectionScheduler.SourceSchedule slow = new MetricCollectionScheduler.SourceSchedule(300000);
        MetricCollectionScheduler.SourceSchedule fast = new MetricCollectionScheduler.SourceSchedule(30000);
        assertTrue(slow.tryAcquire(0));
        assertTrue(fast.tryAcquire(0));
        fast.complete(TimeUnit.SECONDS.toNanos(1));
        assertFalse(slow.tryAcquire(TimeUnit.SECONDS.toNanos(31)));
        assertTrue(fast.tryAcquire(TimeUnit.SECONDS.toNanos(31)));
    }

    @Test void rateLimitBackoffIsSourceLocalAndResetsAfterNonRateLimitedAttempt() {
        MetricCollectionScheduler.SourceSchedule ga4 = new MetricCollectionScheduler.SourceSchedule(60000);
        MetricCollectionScheduler.SourceSchedule other = new MetricCollectionScheduler.SourceSchedule(30000);
        assertTrue(ga4.tryAcquire(0));
        assertEquals(120000L, ga4.complete(0, 0));
        assertFalse(ga4.tryAcquire(TimeUnit.SECONDS.toNanos(119)));
        assertTrue(other.tryAcquire(TimeUnit.SECONDS.toNanos(30)));
        assertTrue(ga4.tryAcquire(TimeUnit.SECONDS.toNanos(120)));
        assertEquals(240000L, ga4.complete(TimeUnit.SECONDS.toNanos(120), 0));
        assertTrue(ga4.tryAcquire(TimeUnit.SECONDS.toNanos(360)));
        assertEquals(1800000L, ga4.complete(TimeUnit.SECONDS.toNanos(360), 1800000));
        assertFalse(ga4.tryAcquire(TimeUnit.SECONDS.toNanos(2159)));
        assertTrue(ga4.tryAcquire(TimeUnit.SECONDS.toNanos(2160)));
        assertEquals(60000L, ga4.complete(TimeUnit.SECONDS.toNanos(2160), -1));
    }

    @Test void oneEarlyRetryThenCircuitCooldownAndRecovery() {
        MetricCollectionScheduler.SourceSchedule source=new MetricCollectionScheduler.SourceSchedule(60000,true);
        assertTrue(source.tryAcquire(0));
        assertEquals(10000L,source.complete(0,MetricCollectionService.TRANSIENT_FAILURE));
        assertEquals("RETRY_SCHEDULED",source.state());
        assertFalse(source.tryAcquire(TimeUnit.SECONDS.toNanos(9)));
        assertTrue(source.tryAcquire(TimeUnit.SECONDS.toNanos(10)));
        assertEquals(60000L,source.complete(TimeUnit.SECONDS.toNanos(10),MetricCollectionService.TRANSIENT_FAILURE));
        assertTrue(source.tryAcquire(TimeUnit.SECONDS.toNanos(70)));
        assertEquals(120000L,source.complete(TimeUnit.SECONDS.toNanos(70),MetricCollectionService.TRANSIENT_FAILURE));
        assertEquals("CIRCUIT_OPEN",source.state());
        assertFalse(source.tryAcquire(TimeUnit.SECONDS.toNanos(189)));
        assertTrue(source.tryAcquire(TimeUnit.SECONDS.toNanos(190)));
        assertEquals("RECOVERY_PROBE",source.snapshot(TimeUnit.SECONDS.toNanos(190),java.time.Instant.EPOCH).get("state"));
        assertEquals(60000L,source.complete(TimeUnit.SECONDS.toNanos(191),MetricCollectionService.SUCCESS));
        assertFalse(source.hasFailures());
        assertEquals("SCHEDULED",source.state());
    }

    @Test void bigQueryNeverReceivesAnEarlyReplayAndRepeatedFailuresExtendItsInterval() {
        MetricCollectionScheduler.SourceSchedule source=new MetricCollectionScheduler.SourceSchedule(300000,false);
        assertTrue(source.tryAcquire(0));
        assertEquals(300000L,source.complete(0,MetricCollectionService.TRANSIENT_FAILURE));
        assertTrue(source.tryAcquire(TimeUnit.MINUTES.toNanos(5)));
        assertEquals(300000L,source.complete(TimeUnit.MINUTES.toNanos(5),MetricCollectionService.TRANSIENT_FAILURE));
        assertTrue(source.tryAcquire(TimeUnit.MINUTES.toNanos(10)));
        assertEquals(600000L,source.complete(TimeUnit.MINUTES.toNanos(10),MetricCollectionService.TRANSIENT_FAILURE));
        assertFalse(source.tryAcquire(TimeUnit.MINUTES.toNanos(19)));
        assertTrue(source.tryAcquire(TimeUnit.MINUTES.toNanos(20)));
    }

    @Test void permanentAndPartialFailuresDoNotGetAnEarlyRetry() {
        MetricCollectionScheduler.SourceSchedule source=new MetricCollectionScheduler.SourceSchedule(30000,true);
        assertTrue(source.tryAcquire(0));
        assertEquals(30000L,source.complete(0,MetricCollectionService.OTHER_FAILURE));
        assertTrue(source.tryAcquire(TimeUnit.SECONDS.toNanos(30)));
        assertEquals(30000L,source.complete(TimeUnit.SECONDS.toNanos(30),MetricCollectionService.PARTIAL));
    }

    @Test void transientClassificationExcludesAuthenticationAndValidationErrors() {
        assertTrue(MetricCollectionService.isTransient(new IllegalStateException(new java.net.SocketTimeoutException())));
        assertTrue(MetricCollectionService.isTransient(new java.net.ConnectException()));
        assertFalse(MetricCollectionService.isTransient(new IllegalArgumentException()));
        assertFalse(MetricCollectionService.isTransient(new org.springframework.web.client.HttpClientErrorException(org.springframework.http.HttpStatus.FORBIDDEN)));
    }

    @Test void sameSourceCannotOverlapAndDelayBeginsAfterCompletion() {
        MetricCollectionScheduler.SourceSchedule source = new MetricCollectionScheduler.SourceSchedule(300000);
        assertTrue(source.tryAcquire(0));
        assertFalse(source.tryAcquire(TimeUnit.MINUTES.toNanos(10)));
        source.complete(TimeUnit.MINUTES.toNanos(10));
        assertFalse(source.tryAcquire(TimeUnit.MINUTES.toNanos(14)));
        assertTrue(source.tryAcquire(TimeUnit.MINUTES.toNanos(15)));
    }
}
