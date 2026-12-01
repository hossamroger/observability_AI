package ae.sharjah.digital.observability.connector;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StartupQualityValidatorTest {
    private static final String P = "quality_startup_";
    private Map<String, Double> cohort() {
        Map<String, Double> m = new HashMap<>();
        m.put("session_start_eligible_sessions", 100d);
        m.put("session_to_first_screen_samples", 90d);
        m.put("session_to_home_samples", 80d);
        m.put(P+"no_screen_sessions", 10d);
        m.put(P+"screen_no_home_sessions", 10d);
        m.put(P+"home_later_sessions", 20d);
        m.put(P+"home_only_earliest_sessions", 50d);
        m.put(P+"home_tied_sessions", 10d);
        m.put(P+"first_zero_sessions", 5d);
        m.put(P+"home_zero_sessions", 3d);
        m.put(P+"unnamed_earliest_sessions", 2d);
        m.put(P+"duplicate_starts_sessions", 1d);
        return m;
    }
    @Test void exclusiveCategoriesReconcileWithExistingCoverage() {
        assertDoesNotThrow(() -> StartupQualityValidator.validate(cohort()));
    }
    @Test void rejectsIncorrectPartitionAndMissingMetric() {
        Map<String, Double> m = cohort();
        m.put(P+"home_tied_sessions", 11d);
        assertThrows(BigQueryCollectionException.class, () -> StartupQualityValidator.validate(m));
        m.put(P+"home_tied_sessions", 10d);
        m.remove(P+"no_screen_sessions");
        assertThrows(BigQueryCollectionException.class, () -> StartupQualityValidator.validate(m));
    }
    @Test void zeroHomeCannotExceedZeroFirstScreen() {
        Map<String, Double> m = cohort();
        m.put(P+"home_zero_sessions", 6d);
        assertThrows(BigQueryCollectionException.class, () -> StartupQualityValidator.validate(m));
    }
    @Test void otherScopesAndLegacyObservationsAreNotRequiredToHaveStartupDiagnostics() {
        Map<String, Double> m = new HashMap<>();
        m.put("session_start_eligible_sessions", 100d);
        assertDoesNotThrow(() -> StartupQualityValidator.validate(m));
    }
    @Test void queryUsesSameCohortAndExplicitTimestampTies() {
        String sql = BigQueryGa4Connector.sql("example.analytics.events_intraday_20260101");
        assertTrue(sql.contains("home_at=first_screen_at AND other_screen_at=first_screen_at"));
        assertTrue(sql.contains("home_at=first_screen_at AND (other_screen_at IS NULL OR other_screen_at>first_screen_at)"));
        assertTrue(sql.contains("COUNTIF(first_screen_at IS NULL)"));
        assertTrue(sql.contains("quality_missing_screen_name_events"));
        assertTrue(sql.contains("FROM startup_quality_metrics"));
        assertEquals(1,sql.split("session_journeys AS",-1).length-1);
        assertEquals("sessions", BigQueryPerformanceSql.metricUnit(P+"home_tied_sessions"));
    }
}
