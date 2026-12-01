package ae.sharjah.digital.observability.connector;

import ae.sharjah.digital.observability.domain.MetricObservation;
import java.time.Instant;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StartupEventDiagnosticsTest {
    private MetricObservation metric(String scope, String name, double value) {
        Instant end = Instant.parse("2026-01-01T00:30:00Z");
        return new MetricObservation("BIGQUERY","ANDROID",scope,name,value,"sessions",
                end.minusSeconds(1800),end,false);
    }

    @Test void evidenceUsesTheSameEligibleSessionsAndDistinctSessionMembership() {
        String sql = BigQueryGa4Connector.sql("example.analytics.events_intraday_20260101");
        assertTrue(sql.contains("firebase_screen_class"));
        assertTrue(sql.contains("FROM session_journeys j JOIN scoped e"));
        assertTrue(sql.contains("e.event_timestamp BETWEEN j.started_at AND j.started_at+300000000"));
        assertTrue(sql.contains("event_timestamp=first_screen_at"));
        assertTrue(sql.contains("first_screen_at IS NULL OR event_timestamp<first_screen_at"));
        assertTrue(sql.contains("startup_event_members AS (SELECT DISTINCT"));
        assertTrue(sql.contains("PARTITION BY platform,prefix ORDER BY n DESC,label)<=10"));
        assertTrue(sql.contains("audit_version_same_timestamp_sessions"));
        assertEquals(1,sql.split("session_journeys AS",-1).length-1);
    }

    @Test void labelCannotExceedApplicableCohort() {
        assertDoesNotThrow(() -> BigQueryAggregateValidator.validate(Arrays.asList(
                metric("GA4_INTRADAY","session_to_first_screen_samples",20),
                metric("STARTUP_SCREEN:v_example","audit_observed_sessions",20))));
        assertThrows(BigQueryCollectionException.class, () -> BigQueryAggregateValidator.validate(Arrays.asList(
                metric("GA4_INTRADAY","session_to_first_screen_samples",20),
                metric("STARTUP_SCREEN:v_example","audit_observed_sessions",21))));
    }

    @Test void versionEvidenceReconcilesWithExistingCoverage() {
        String scope="APP_VERSION:1.0";
        assertDoesNotThrow(() -> BigQueryAggregateValidator.validate(Arrays.asList(
                metric(scope,"session_start_eligible_sessions",20),
                metric(scope,"session_to_first_screen_samples",18),
                metric(scope,"session_to_home_samples",17),
                metric(scope,"audit_version_no_screen_sessions",2),
                metric(scope,"audit_version_no_home_sessions",3),
                metric(scope,"audit_version_same_timestamp_sessions",16))));
        assertThrows(BigQueryCollectionException.class, () -> BigQueryAggregateValidator.validate(Arrays.asList(
                metric(scope,"session_start_eligible_sessions",20),
                metric(scope,"session_to_first_screen_samples",18),
                metric(scope,"session_to_home_samples",17),
                metric(scope,"audit_version_no_screen_sessions",3),
                metric(scope,"audit_version_no_home_sessions",3),
                metric(scope,"audit_version_same_timestamp_sessions",16))));
    }
}
