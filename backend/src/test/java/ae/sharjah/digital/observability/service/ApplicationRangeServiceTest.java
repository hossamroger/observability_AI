package ae.sharjah.digital.observability.service;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class ApplicationRangeServiceTest {
    private final Instant latest = Instant.parse("2026-11-25T00:13:00Z");

    @Test void failedReportExposesSafeCategoryAndPreservesCostCooldown() {
        ae.sharjah.digital.observability.connector.BigQueryGa4Connector connector=org.mockito.Mockito.mock(ae.sharjah.digital.observability.connector.BigQueryGa4Connector.class);
        @SuppressWarnings("unchecked")
        org.springframework.beans.factory.ObjectProvider<ae.sharjah.digital.observability.connector.BigQueryGa4Connector> provider=org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class);
        org.mockito.Mockito.when(provider.getIfAvailable()).thenReturn(connector);
        org.mockito.Mockito.when(connector.latestAvailableEnd()).thenReturn(latest);
        org.mockito.Mockito.when(connector.collectExplorer(org.mockito.ArgumentMatchers.any(Instant.class),org.mockito.ArgumentMatchers.any(Instant.class)))
            .thenThrow(new IllegalStateException(new java.net.SocketTimeoutException("private endpoint")));
        ApplicationRangeService service=new ApplicationRangeService(provider,true,60);
        AnalyticsReportException failure=assertThrows(AnalyticsReportException.class,()->service.explorer(30,null,null));
        assertEquals("NETWORK_TIMEOUT",failure.code);
        assertNotNull(failure.reportId);
        AnalyticsReportException cooldown=assertThrows(AnalyticsReportException.class,()->service.explorer(30,null,null));
        assertEquals("REPORT_COOLDOWN",cooldown.code);
        assertTrue(cooldown.retryAfterSeconds>0&&cooldown.retryAfterSeconds<=60);
        org.mockito.Mockito.verify(connector,org.mockito.Mockito.times(1)).collectExplorer(org.mockito.ArgumentMatchers.any(Instant.class),org.mockito.ArgumentMatchers.any(Instant.class));
    }

    @Test void relativeRangeUsesAlignedEndAndExactDuration() {
        Instant[] range = ApplicationRangeService.resolveWindow(60, null, null, latest);
        assertEquals(Instant.parse("2026-11-24T23:10:00Z"), range[0]);
        assertEquals(Instant.parse("2026-11-25T00:10:00Z"), range[1]);
    }

    @Test void customRangePreservesExactInstants() {
        Instant[] range = ApplicationRangeService.resolveWindow(null, "2026-11-24T22:11:00Z", "2026-11-25T00:11:00Z", latest);
        assertEquals(Instant.parse("2026-11-24T22:11:00Z"), range[0]);
        assertEquals(Instant.parse("2026-11-25T00:11:00Z"), range[1]);
    }

    @Test void rejectsUnboundedFutureMixedAndUnsupportedRanges() {
        assertThrows(ResponseStatusException.class, () -> ApplicationRangeService.resolveWindow(11, null, null, latest));
        assertThrows(ResponseStatusException.class, () -> ApplicationRangeService.resolveWindow(30, "2026-11-24T22:11:00Z", null, latest));
        assertThrows(ResponseStatusException.class, () -> ApplicationRangeService.resolveWindow(null, "2026-11-01T00:00:00Z", latest.toString(), latest));
        assertThrows(ResponseStatusException.class, () -> ApplicationRangeService.resolveWindow(null, "2026-11-25T00:00:00Z", "2026-11-25T00:14:00Z", latest));
        assertThrows(ResponseStatusException.class, () -> ApplicationRangeService.resolveWindow(null, "2026-11-25T00:12:00Z", latest.toString(), latest));
    }
}
