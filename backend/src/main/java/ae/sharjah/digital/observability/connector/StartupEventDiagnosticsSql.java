package ae.sharjah.digital.observability.connector;

/** Bounded aggregate evidence for the existing startup cohort. No raw identifiers leave BigQuery. */
final class StartupEventDiagnosticsSql {
    private StartupEventDiagnosticsSql() { }

    private static String safeLabel(String expression) {
        return "IF(REGEXP_CONTAINS(" + expression + ",r'^[A-Za-z_][A-Za-z0-9_.$-]{0,63}$'),"
                + "CONCAT('v_',"+expression+"),'unknown')";
    }

    static String appendMetrics() {
        return ", startup_evidence AS (SELECT j.platform,j.user_pseudo_id,j.session_id,j.started_at,j.first_screen_at, "
            + "e.event_name,e.event_timestamp,e.screen_name,e.screen_class FROM session_journeys j JOIN scoped e "
            + "ON j.platform=e.platform AND j.user_pseudo_id=e.user_pseudo_id AND j.session_id=e.session_id "
            + "AND e.event_timestamp BETWEEN j.started_at AND j.started_at+300000000), "
            + "earliest_labels AS (SELECT platform,user_pseudo_id,session_id, "
            + "IF(COUNT(DISTINCT "+safeLabel("screen_name")+")=1,MAX("+safeLabel("screen_name")+"),'multiple') AS name_label, "
            + "IF(COUNT(DISTINCT "+safeLabel("screen_class")+")=1,MAX("+safeLabel("screen_class")+"),'multiple') AS class_label "
            + "FROM startup_evidence WHERE event_name='screen_view' AND event_timestamp=first_screen_at "
            + "GROUP BY platform,user_pseudo_id,session_id), "
            + "startup_label_counts AS (SELECT platform,'STARTUP_SCREEN:' AS prefix,name_label AS label,COUNT(*) AS n FROM earliest_labels GROUP BY platform,label "
            + "UNION ALL SELECT platform,'STARTUP_CLASS:',class_label,COUNT(*) FROM earliest_labels GROUP BY platform,class_label), "
            + "startup_event_members AS (SELECT DISTINCT platform,IF(first_screen_at IS NULL,'STARTUP_NO_SCREEN_EVENT:','STARTUP_BEFORE_EVENT:') AS prefix, "
            + "CONCAT('v_',event_name) AS label,user_pseudo_id,session_id "
            + "FROM startup_evidence WHERE event_name NOT IN ('session_start','screen_view') "
            + "AND REGEXP_CONTAINS(event_name,r'^[A-Za-z_][A-Za-z0-9_]{0,39}$') "
            + "AND (first_screen_at IS NULL OR event_timestamp<first_screen_at) ), "
            + "startup_event_counts AS (SELECT platform,prefix,label,COUNT(*) AS n FROM startup_event_members GROUP BY platform,prefix,label), "
            + "startup_dimension_counts AS (SELECT * FROM startup_label_counts UNION ALL SELECT * FROM startup_event_counts), "
            + "startup_dimension_metrics AS (SELECT platform,'audit_observed_sessions' AS metric_name,CAST(n AS FLOAT64) AS metric_value, "
            + "CONCAT(prefix,label) AS metric_scope FROM startup_dimension_counts "
            + "QUALIFY ROW_NUMBER() OVER(PARTITION BY platform,prefix ORDER BY n DESC,label)<=10)";
    }
}
