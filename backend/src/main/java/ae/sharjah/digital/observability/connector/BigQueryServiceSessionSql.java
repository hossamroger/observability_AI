package ae.sharjah.digital.observability.connector;

import java.util.ArrayList;
import java.util.List;

/** A bounded, single-service session cohort; never infers transaction completion. */
final class BigQueryServiceSessionSql {
    private BigQueryServiceSessionSql(){}
    static String sql(List<String> tables){
        if(tables.isEmpty())throw new IllegalArgumentException("Missing export tables");
        List<String> parts=new ArrayList<>();
        for(String table:tables)parts.add("SELECT event_name,event_timestamp,user_pseudo_id, "
            +"ARRAY(SELECT DISTINCT p.value.int_value FROM UNNEST(event_params) p WHERE p.key='ga_session_id' AND p.value.int_value IS NOT NULL) AS session_values, "
            +"EXISTS(SELECT 1 FROM UNNEST(event_params) p WHERE p.key='ga_session_id' AND (p.value.string_value IS NOT NULL OR p.value.float_value IS NOT NULL OR p.value.double_value IS NOT NULL)) AS session_bad, "
            +"ARRAY(SELECT DISTINCT val FROM UNNEST(event_params) p CROSS JOIN UNNEST([NULLIF(TRIM(p.value.string_value),''),IF(@allow_numeric_id,CAST(p.value.int_value AS STRING),NULL)]) val WHERE p.key=@service_key AND val IS NOT NULL) AS service_values, "
            +"EXISTS(SELECT 1 FROM UNNEST(event_params) p WHERE p.key=@service_key AND ((NOT @allow_numeric_id AND p.value.int_value IS NOT NULL) OR p.value.float_value IS NOT NULL OR p.value.double_value IS NOT NULL)) AS service_bad "
            +"FROM `"+table+"` WHERE event_timestamp>=UNIX_MICROS(@start) AND event_timestamp<UNIX_MICROS(@end) "
            +"AND platform=@service_platform AND event_name IN (@start_event,@outcome_event) "
            +"AND ((platform='WEB' AND stream_id=@web) OR (platform='ANDROID' AND stream_id=@android) OR (platform='IOS' AND stream_id=@ios)) "
            +"AND NOT EXISTS (SELECT 1 FROM UNNEST(event_params) p WHERE p.key IN ('environment','environment_std') AND p.value.string_value IS NOT NULL "
            +"AND LOWER(TRIM(p.value.string_value)) NOT IN ('prd','production'))");
        return "WITH raw_events AS ("+String.join(" UNION ALL ",parts)+"), normalized AS (SELECT event_name,event_timestamp, "
            +"IF(NULLIF(TRIM(user_pseudo_id),'') IS NOT NULL AND ARRAY_LENGTH(session_values)=1 AND NOT session_bad,TO_JSON_STRING(STRUCT(user_pseudo_id,session_values[SAFE_OFFSET(0)] AS session_id)),NULL) AS session_key, "
            +"IF(ARRAY_LENGTH(service_values)=1 AND NOT service_bad AND (REGEXP_CONTAINS(service_values[SAFE_OFFSET(0)],r'^[A-Z]{2,8}-[0-9]{2,6}$') OR (@allow_numeric_id AND REGEXP_CONTAINS(service_values[SAFE_OFFSET(0)],r'^[0-9]{1,12}$'))),service_values[SAFE_OFFSET(0)],NULL) AS service_id "
            +"FROM raw_events), anchor_sessions AS (SELECT session_key,MIN(event_timestamp) AS start_ts,COUNT(*) AS anchor_events, "
            +"COUNTIF(service_id IS NULL) AS invalid_anchors,COUNT(DISTINCT service_id) AS service_count,ANY_VALUE(service_id) AS service_id "
            +"FROM normalized WHERE event_name=@start_event AND session_key IS NOT NULL GROUP BY session_key), "
            +"classified AS (SELECT *,CASE WHEN invalid_anchors>0 THEN 'INVALID_SERVICE' WHEN service_count!=1 THEN 'MULTIPLE_SERVICES' ELSE 'ELIGIBLE' END AS quality FROM anchor_sessions), "
            +"targets AS (SELECT DISTINCT session_key,event_timestamp FROM normalized WHERE event_name=@outcome_event AND session_key IS NOT NULL), "
            +"matched AS (SELECT a.session_key,a.service_id,a.start_ts,a.anchor_events,MIN(t.event_timestamp) AS target_ts FROM classified a "
            +"LEFT JOIN targets t ON a.session_key=t.session_key AND t.event_timestamp>a.start_ts AND t.event_timestamp<a.start_ts+@followup_us "
            +"WHERE a.quality='ELIGIBLE' GROUP BY a.session_key,a.service_id,a.start_ts,a.anchor_events), "
            +"cohort AS (SELECT service_id,anchor_events,CASE WHEN start_ts+@followup_us>UNIX_MICROS(@end) THEN 'OBSERVING' "
            +"WHEN target_ts IS NULL THEN 'NOT_REACHED' ELSE 'REACHED' END AS status,(target_ts-start_ts)/1000.0 AS elapsed_ms FROM matched), "
            +"service_rows AS (SELECT 'SERVICE' AS kind,service_id AS label,COUNT(*) AS sessions,SUM(anchor_events) AS events, "
            +"COUNTIF(status='REACHED') AS reached,COUNTIF(status='NOT_REACHED') AS not_reached,COUNTIF(status='OBSERVING') AS observing, "
            +"AVG(IF(status='REACHED',elapsed_ms,NULL)) AS avg_ms,APPROX_QUANTILES(IF(status='REACHED',elapsed_ms,NULL),100 IGNORE NULLS)[SAFE_OFFSET(95)] AS p95_ms "
            +"FROM cohort GROUP BY service_id), "
            +"quality_rows AS (SELECT 'QUALITY' AS kind,quality AS label,COUNT(*) AS sessions,SUM(anchor_events) AS events,0 AS reached,0 AS not_reached,0 AS observing,CAST(NULL AS FLOAT64) AS avg_ms,CAST(NULL AS FLOAT64) AS p95_ms FROM classified GROUP BY quality "
            +"UNION ALL SELECT 'QUALITY','MISSING_SESSION',0,COUNT(*),0,0,0,NULL,NULL FROM normalized WHERE event_name=@start_event AND session_key IS NULL "
            +"UNION ALL SELECT 'QUALITY','TARGET_MISSING_SESSION',0,COUNT(*),0,0,0,NULL,NULL FROM normalized WHERE event_name=@outcome_event AND session_key IS NULL), "
            +"all_rows AS (SELECT * FROM service_rows UNION ALL SELECT * FROM quality_rows) "
            +"SELECT kind,label,sessions,events,reached,not_reached,observing,avg_ms,p95_ms FROM all_rows ORDER BY kind,label LIMIT 5001";
    }
}
