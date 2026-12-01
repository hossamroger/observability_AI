package ae.sharjah.digital.observability.connector;

/** Discovery returns aggregates only. No event parameter values, URLs or user identifiers. */
final class BigQueryExplorerSql {
    private BigQueryExplorerSql() { }

    private static String label(String expression) {
        return "IF(REGEXP_CONTAINS("+expression+",r'^[A-Za-z_][A-Za-z0-9_.$-]{0,63}$'),CONCAT('v_',"+expression+"),'unknown')";
    }

    static String append() {
        return ", explorer_events AS (SELECT platform,"+label("event_name")+" AS event_label, "
            + "event_name, "+label("screen_name")+" AS screen_label, "+label("screen_class")+" AS class_label, "
            + "IF(REGEXP_CONTAINS(app_version,r'^[A-Za-z0-9][A-Za-z0-9._+-]{0,63}$'),CONCAT('v_',app_version),'unknown') AS version_label, "
            + "user_pseudo_id,IF(user_pseudo_id IS NOT NULL AND session_id IS NOT NULL,TO_JSON_STRING(STRUCT(user_pseudo_id,session_id)),NULL) AS session_key, "
            + "parameter_keys FROM scoped), "
            + "event_rows AS (SELECT platform,'EVENT' AS kind,event_label AS label,'' AS detail,'' AS version, "
            + "COUNT(*) AS events,COUNT(DISTINCT session_key) AS sessions,COUNT(DISTINCT user_pseudo_id) AS users FROM explorer_events GROUP BY platform,label), "
            + "screen_rows AS (SELECT platform,'SCREEN' AS kind,screen_label AS label,class_label AS detail,version_label AS version, "
            + "COUNT(*) AS events,COUNT(DISTINCT session_key) AS sessions,COUNT(DISTINCT user_pseudo_id) AS users "
            + "FROM explorer_events WHERE platform IN ('ANDROID','IOS') AND event_name='screen_view' GROUP BY platform,label,detail,version), "
            + "screen_totals AS (SELECT platform,'SCREEN' AS kind,screen_label AS label,class_label AS detail,'' AS version, "
            + "COUNT(*) AS events,COUNT(DISTINCT session_key) AS sessions,COUNT(DISTINCT user_pseudo_id) AS users "
            + "FROM explorer_events WHERE platform IN ('ANDROID','IOS') AND event_name='screen_view' GROUP BY platform,label,detail), "
            + "parameter_rows AS (SELECT platform,'PARAMETER' AS kind,event_label AS label,parameter_key AS detail,'' AS version, "
            + "COUNT(*) AS events,COUNT(DISTINCT session_key) AS sessions,COUNT(DISTINCT user_pseudo_id) AS users "
            + "FROM explorer_events CROSS JOIN UNNEST(ARRAY(SELECT DISTINCT "+label("k")+" FROM UNNEST(parameter_keys) k)) parameter_key "
            + "GROUP BY platform,label,detail), "
            + "all_rows AS (SELECT * FROM event_rows UNION ALL SELECT * FROM screen_rows UNION ALL SELECT * FROM screen_totals UNION ALL SELECT * FROM parameter_rows) "
            + "SELECT platform,kind,label,detail,version,events,sessions,users FROM all_rows "
            + "ORDER BY platform,kind,events DESC,label,detail,version LIMIT 5001";
    }
}
