package ae.sharjah.digital.observability.connector;

import java.util.Map;

/** All five categories partition the eligible session cohort; diagnostics never assert failure. */
final class StartupQualityValidator {
    private StartupQualityValidator() { }

    static void validate(Map<String, Double> metrics) {
        String prefix = "quality_startup_";
        if (!metrics.keySet().stream().anyMatch(key -> key.startsWith(prefix))) return;
        double noScreen = required(metrics, prefix + "no_screen_sessions");
        double screenNoHome = required(metrics, prefix + "screen_no_home_sessions");
        double later = required(metrics, prefix + "home_later_sessions");
        double only = required(metrics, prefix + "home_only_earliest_sessions");
        double tied = required(metrics, prefix + "home_tied_sessions");
        double eligible = required(metrics, "session_start_eligible_sessions");
        double first = required(metrics, "session_to_first_screen_samples");
        double home = required(metrics, "session_to_home_samples");
        require(noScreen + screenNoHome + later + only + tied == eligible);
        require(screenNoHome + later + only + tied == first);
        require(later + only + tied == home);
        double firstZero = required(metrics, prefix + "first_zero_sessions");
        double homeZero = required(metrics, prefix + "home_zero_sessions");
        require(homeZero <= firstZero && firstZero <= first && homeZero <= only + tied);
        require(required(metrics, prefix + "unnamed_earliest_sessions") <= first);
        require(required(metrics, prefix + "duplicate_starts_sessions") <= eligible);
    }

    private static double required(Map<String, Double> metrics, String name) {
        Double value = metrics.get(name);
        require(value != null);
        return value;
    }
    private static void require(boolean condition) {
        if (!condition) throw new BigQueryCollectionException(BigQueryCollectionException.Category.INVALID_RESULT);
    }
}
