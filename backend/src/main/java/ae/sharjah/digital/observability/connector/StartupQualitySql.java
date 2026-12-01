package ae.sharjah.digital.observability.connector;

/** Exclusive observed journey categories; timestamp equality does not establish device event order. */
final class StartupQualitySql {
    private StartupQualitySql() { }

    static String appendMetrics() {
        return ", startup_quality AS (SELECT platform, "
            + "COUNTIF(first_screen_at IS NULL) AS no_screen, "
            + "COUNTIF(first_screen_at IS NOT NULL AND home_at IS NULL) AS screen_no_home, "
            + "COUNTIF(home_at>first_screen_at) AS home_later, "
            + "COUNTIF(home_at=first_screen_at AND (other_screen_at IS NULL OR other_screen_at>first_screen_at)) AS home_only_earliest, "
            + "COUNTIF(home_at=first_screen_at AND other_screen_at=first_screen_at) AS home_tied, "
            + "COUNTIF(first_screen_at=started_at) AS first_zero, "
            + "COUNTIF(home_at=started_at) AS home_zero, "
            + "COUNTIF(unnamed_screen_at=first_screen_at) AS unnamed_earliest, "
            + "COUNTIF(start_event_count>1) AS duplicate_starts "
            + "FROM session_journeys GROUP BY platform), "
            + "startup_quality_metrics AS (SELECT platform,m.metric_name,CAST(m.metric_value AS FLOAT64) AS metric_value "
            + "FROM startup_quality, UNNEST(["
            + "STRUCT('quality_startup_no_screen_sessions' AS metric_name,no_screen AS metric_value), "
            + "STRUCT('quality_startup_screen_no_home_sessions',screen_no_home), "
            + "STRUCT('quality_startup_home_later_sessions',home_later), "
            + "STRUCT('quality_startup_home_only_earliest_sessions',home_only_earliest), "
            + "STRUCT('quality_startup_home_tied_sessions',home_tied), "
            + "STRUCT('quality_startup_first_zero_sessions',first_zero), "
            + "STRUCT('quality_startup_home_zero_sessions',home_zero), "
            + "STRUCT('quality_startup_unnamed_earliest_sessions',unnamed_earliest), "
            + "STRUCT('quality_startup_duplicate_starts_sessions',duplicate_starts)]) m)";
    }
}
