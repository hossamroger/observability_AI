package ae.sharjah.digital.observability.connector;

/** Observed screen paths, not native rendering or user-action latency. */
final class BigQueryScreenFlowSql {
    private BigQueryScreenFlowSql() { }

    private static String label(String expression) {
        return "IF(REGEXP_CONTAINS("+expression+",r'^[A-Za-z_][A-Za-z0-9_.$-]{0,63}$'),CONCAT('v_',"+expression+"),'unknown')";
    }
    static String append() {
        return ", mobile_events AS (SELECT platform,event_name,event_timestamp,user_pseudo_id,session_id, "
            + label("screen_name")+" AS screen_label, "+label("screen_class")+" AS class_label, "
            + "IF(REGEXP_CONTAINS(app_version,r'^[A-Za-z0-9][A-Za-z0-9._+-]{0,63}$'),CONCAT('v_',app_version),'unknown') AS version_label, "
            + "engagement_ms, IF(user_pseudo_id IS NOT NULL AND session_id IS NOT NULL,TO_JSON_STRING(STRUCT(user_pseudo_id,session_id)),NULL) AS session_key "
            + "FROM scoped WHERE platform IN ('ANDROID','IOS')), "
            // A timestamp with different screen pairs is an ordering barrier, never silently skipped.
            + "screen_times AS (SELECT platform,session_key,event_timestamp, "
            + "COUNT(DISTINCT TO_JSON_STRING(STRUCT(screen_label,class_label)))=1 AND COUNTIF(screen_label='unknown' AND class_label='unknown')=0 AS ordered, "
            + "MIN(screen_label) AS label,MIN(class_label) AS detail, "
            + "IF(COUNT(DISTINCT version_label)=1,MIN(version_label),'unknown') AS version "
            + "FROM mobile_events WHERE event_name='screen_view' AND session_key IS NOT NULL GROUP BY platform,session_key,event_timestamp), "
            + "screen_sequence AS (SELECT *, LEAD(event_timestamp) OVER w AS next_ts, LEAD(ordered) OVER w AS next_ordered, "
            + "LEAD(label) OVER w AS next_label, LEAD(detail) OVER w AS next_detail "
            + "FROM screen_times WINDOW w AS (PARTITION BY platform,session_key ORDER BY event_timestamp)), "
            + "screen_rows AS (SELECT platform,'SCREEN' AS kind,label,detail,'' AS next_label,'' AS next_detail,COALESCE(version,'') AS version, "
            + "COUNT(*) AS observations, COUNT(DISTINCT session_key) AS sessions,COUNTIF(next_ts IS NULL) AS terminal, "
            + "COUNTIF(next_ordered IS FALSE) AS blocked, CAST(NULL AS FLOAT64) AS total_ms,CAST(NULL AS FLOAT64) AS average_ms, "
            + "CAST(NULL AS FLOAT64) AS p50,CAST(NULL AS FLOAT64) AS p95,CAST(NULL AS FLOAT64) AS p99 "
            + "FROM screen_sequence WHERE ordered GROUP BY GROUPING SETS ((platform,label,detail),(platform,label,detail,version))), "
            + "edge_samples AS (SELECT platform,session_key,label,detail,next_label,next_detail,version,(next_ts-event_timestamp)/1000.0 AS elapsed_ms "
            + "FROM screen_sequence WHERE ordered AND next_ordered AND next_ts>event_timestamp), "
            + "edge_stats AS (SELECT platform,label,detail,next_label,next_detail,COALESCE(version,'') AS version,COUNT(*) AS observations, "
            + "COUNT(DISTINCT session_key) AS sessions, AVG(elapsed_ms) AS average_ms,APPROX_QUANTILES(elapsed_ms,100) AS q "
            + "FROM edge_samples GROUP BY GROUPING SETS ((platform,label,detail,next_label,next_detail),(platform,label,detail,next_label,next_detail,version))), "
            + "edge_rows AS (SELECT platform,'TRANSITION' AS kind,label,detail,next_label,next_detail,version,observations,sessions, "
            + "0 AS terminal,0 AS blocked,CAST(NULL AS FLOAT64) AS total_ms,average_ms,q[SAFE_OFFSET(50)] AS p50,q[SAFE_OFFSET(95)] AS p95,q[SAFE_OFFSET(99)] AS p99 FROM edge_stats), "
            // Attribute only the exported engagement value to the labels on its own event.
            + "engagement_rows AS (SELECT platform,'ENGAGEMENT' AS kind,screen_label AS label,class_label AS detail,'' AS next_label,'' AS next_detail, "
            + "COALESCE(version_label,'') AS version,COUNT(*) AS observations,COUNT(DISTINCT session_key) AS sessions,0 AS terminal,0 AS blocked, "
            + "SUM(CAST(engagement_ms AS FLOAT64)) AS total_ms,AVG(CAST(engagement_ms AS FLOAT64)) AS average_ms, "
            + "CAST(NULL AS FLOAT64) AS p50,CAST(NULL AS FLOAT64) AS p95,CAST(NULL AS FLOAT64) AS p99 "
            + "FROM mobile_events WHERE engagement_ms>0 GROUP BY GROUPING SETS ((platform,screen_label,class_label),(platform,screen_label,class_label,version_label))), "
            + "quality_rows AS (SELECT platform,'QUALITY' AS kind,'unknown' AS label,'' AS detail,'' AS next_label,'' AS next_detail,'' AS version, "
            + "COUNT(*) AS observations,COUNT(DISTINCT session_key) AS sessions,COUNTIF(NOT ordered) AS terminal,0 AS blocked, "
            + "CAST(NULL AS FLOAT64) AS total_ms,CAST(NULL AS FLOAT64) AS average_ms,CAST(NULL AS FLOAT64) AS p50,CAST(NULL AS FLOAT64) AS p95,CAST(NULL AS FLOAT64) AS p99 "
            + "FROM screen_times GROUP BY platform), "
            + "missing_rows AS (SELECT platform,'MISSING_KEY' AS kind,'unknown' AS label,'' AS detail,'' AS next_label,'' AS next_detail,'' AS version, "
            + "COUNT(*) AS observations,0 AS sessions,0 AS terminal,0 AS blocked,CAST(NULL AS FLOAT64) AS total_ms,CAST(NULL AS FLOAT64) AS average_ms, "
            + "CAST(NULL AS FLOAT64) AS p50,CAST(NULL AS FLOAT64) AS p95,CAST(NULL AS FLOAT64) AS p99 "
            + "FROM mobile_events WHERE event_name='screen_view' AND session_key IS NULL GROUP BY platform), "
            + "flow_rows AS (SELECT * FROM screen_rows UNION ALL SELECT * FROM edge_rows UNION ALL SELECT * FROM engagement_rows UNION ALL SELECT * FROM quality_rows UNION ALL SELECT * FROM missing_rows) "
            + "SELECT * FROM flow_rows ORDER BY platform,kind,observations DESC,label,detail,next_label,next_detail,version LIMIT 5001";
    }
}
