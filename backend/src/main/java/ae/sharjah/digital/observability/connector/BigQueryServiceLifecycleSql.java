package ae.sharjah.digital.observability.connector;

import java.util.ArrayList;
import java.util.List;

/** Strict per-platform, per-service observed correlation. Raw transaction IDs never leave BigQuery. */
final class BigQueryServiceLifecycleSql {
    private BigQueryServiceLifecycleSql(){}
    private static String strings(String key,boolean integers){
        return "ARRAY(SELECT DISTINCT val FROM UNNEST(event_params) p CROSS JOIN UNNEST([NULLIF(TRIM(p.value.string_value),''),"
            +(integers?"CAST(p.value.int_value AS STRING)":"CAST(NULL AS STRING)")
            +"]) val WHERE p.key="+key+" AND val IS NOT NULL)";
    }
    private static String unsupported(String key,boolean integers){
        return "EXISTS(SELECT 1 FROM UNNEST(event_params) p WHERE p.key="+key+" AND ("
            +(integers?"":"p.value.int_value IS NOT NULL OR ")+"p.value.float_value IS NOT NULL OR p.value.double_value IS NOT NULL))";
    }
    static String sql(List<String> tables){
        if(tables.isEmpty())throw new IllegalArgumentException("Missing export tables");
        List<String> selects=new ArrayList<>();
        for(String table:tables) selects.add("SELECT event_name,event_timestamp, "
            +strings("@service_key",true)+" AS service_values, "+unsupported("@service_key",true)+" AS service_bad, "
            +strings("@correlation_key",true)+" AS correlation_values, "+unsupported("@correlation_key",true)+" AS correlation_bad, "
            +strings("@result_key",false)+" AS result_values, "+unsupported("@result_key",false)+" AS result_bad, "
            +strings("@filter_key",false)+" AS filter_values, "+unsupported("@filter_key",false)+" AS filter_bad "
            +"FROM `"+table+"` WHERE event_timestamp>=UNIX_MICROS(@start) AND event_timestamp<UNIX_MICROS(@end) "
            +"AND platform=@service_platform AND event_name IN (@start_event,@outcome_event) "
            +"AND ((platform='WEB' AND stream_id=@web) OR (platform='ANDROID' AND stream_id=@android) OR (platform='IOS' AND stream_id=@ios)) "
            +"AND NOT EXISTS (SELECT 1 FROM UNNEST(event_params) p WHERE p.key IN ('environment','environment_std') "
            +"AND p.value.string_value IS NOT NULL AND LOWER(TRIM(p.value.string_value)) NOT IN ('prd','production'))");
        return "WITH raw_events AS ("+String.join(" UNION ALL ",selects)+"), normalized AS (SELECT event_name,event_timestamp, "
            +"IF(ARRAY_LENGTH(service_values)=1 AND NOT service_bad AND (REGEXP_CONTAINS(service_values[SAFE_OFFSET(0)],r'^[A-Z]{2,8}-[0-9]{2,6}$') "
            +"OR (@allow_numeric_id AND REGEXP_CONTAINS(service_values[SAFE_OFFSET(0)],r'^[0-9]{1,12}$'))),service_values[SAFE_OFFSET(0)],NULL) AS service_id, "
            +"IF(ARRAY_LENGTH(correlation_values)=1 AND NOT correlation_bad AND LENGTH(correlation_values[SAFE_OFFSET(0)])<=256,correlation_values[SAFE_OFFSET(0)],NULL) AS correlation_id, "
            +"CASE WHEN ARRAY_LENGTH(result_values)!=1 OR result_bad THEN 'UNKNOWN' "
            +"WHEN LOWER(result_values[SAFE_OFFSET(0)])=LOWER(@success_value) THEN 'SUCCESS' "
            +"WHEN LOWER(result_values[SAFE_OFFSET(0)])=LOWER(@failure_value) THEN 'FAILURE' ELSE 'UNKNOWN' END AS outcome, "
            +"(@filter_key='' OR (ARRAY_LENGTH(filter_values)=1 AND NOT filter_bad AND LOWER(filter_values[SAFE_OFFSET(0)])=LOWER(@filter_value))) AS outcome_selected "
            +"FROM raw_events), "
            +"conflicts AS (SELECT correlation_id FROM normalized WHERE correlation_id IS NOT NULL AND service_id IS NOT NULL "
            +"GROUP BY correlation_id HAVING COUNT(DISTINCT service_id)>1), "
            +"classified AS (SELECT n.*,CASE WHEN service_id IS NULL THEN 'INVALID_SERVICE' WHEN n.correlation_id IS NULL THEN 'INVALID_CORRELATION' "
            +"WHEN c.correlation_id IS NOT NULL THEN 'CONFLICTING_SERVICE' ELSE 'ELIGIBLE' END AS quality FROM normalized n LEFT JOIN conflicts c ON n.correlation_id=c.correlation_id), "
            +"starts AS (SELECT service_id,correlation_id,MIN(event_timestamp) AS start_ts,COUNT(*) AS start_events "
            +"FROM classified WHERE event_name=@start_event AND quality='ELIGIBLE' GROUP BY service_id,correlation_id), "
            +"terminal_events AS (SELECT service_id,correlation_id,event_timestamp, "
            +"IF(COUNT(DISTINCT outcome)=1,ANY_VALUE(outcome),'AMBIGUOUS') AS outcome "
            +"FROM classified WHERE event_name=@outcome_event AND outcome_selected AND quality='ELIGIBLE' GROUP BY service_id,correlation_id,event_timestamp), "
            +"latest AS (SELECT s.service_id,s.correlation_id,s.start_ts,s.start_events, "
            +"ARRAY_AGG(IF(t.event_timestamp IS NULL,NULL,STRUCT(t.event_timestamp AS ts,t.outcome AS status)) IGNORE NULLS ORDER BY t.event_timestamp DESC LIMIT 1)[SAFE_OFFSET(0)] AS last_signal "
            +"FROM starts s LEFT JOIN terminal_events t ON t.service_id=s.service_id AND t.correlation_id=s.correlation_id "
            +"AND t.event_timestamp>=s.start_ts AND t.event_timestamp<s.start_ts+@followup_us GROUP BY s.service_id,s.correlation_id,s.start_ts,s.start_events), "
            +"cohort AS (SELECT service_id,start_events,CASE WHEN start_ts+@followup_us>UNIX_MICROS(@end) THEN 'OBSERVING' "
            +"WHEN last_signal IS NULL THEN 'NO_OUTCOME' WHEN last_signal.ts=start_ts THEN 'AMBIGUOUS' ELSE last_signal.status END AS status, "
            +"(last_signal.ts-start_ts)/1000.0 AS elapsed_ms FROM latest), "
            +"service_rows AS (SELECT 'SERVICE' AS kind,service_id AS label,COUNT(*) AS transactions,SUM(start_events) AS events, "
            +"COUNTIF(status='SUCCESS') AS successes,COUNTIF(status='FAILURE') AS failures,COUNTIF(status='NO_OUTCOME') AS no_outcome, "
            +"COUNTIF(status IN ('UNKNOWN','AMBIGUOUS')) AS unknown_outcome,COUNTIF(status='OBSERVING') AS observing, "
            +"COUNTIF(status='SUCCESS') AS samples,AVG(IF(status='SUCCESS',elapsed_ms,NULL)) AS avg_ms, "
            +"APPROX_QUANTILES(IF(status='SUCCESS',elapsed_ms,NULL),100 IGNORE NULLS)[SAFE_OFFSET(95)] AS p95_ms, "
            +"APPROX_QUANTILES(IF(status='SUCCESS',elapsed_ms,NULL),100 IGNORE NULLS)[SAFE_OFFSET(50)] AS p50_ms, "
            +"APPROX_QUANTILES(IF(status='SUCCESS',elapsed_ms,NULL),100 IGNORE NULLS)[SAFE_OFFSET(99)] AS p99_ms FROM cohort GROUP BY service_id), "
            +"quality_rows AS (SELECT 'QUALITY' AS kind,CONCAT(IF(event_name=@start_event,'START_','OUTCOME_'),quality) AS label, "
            +"0 AS transactions,COUNT(*) AS events,0 AS successes,0 AS failures,0 AS no_outcome,0 AS unknown_outcome,0 AS observing,0 AS samples, "
            +"CAST(NULL AS FLOAT64) AS avg_ms,CAST(NULL AS FLOAT64) AS p95_ms, CAST(NULL AS FLOAT64) AS p50_ms, CAST(NULL AS FLOAT64) AS p99_ms FROM classified "
            +"WHERE event_name=@start_event OR outcome_selected GROUP BY label), "
            +"all_rows AS (SELECT * FROM service_rows UNION ALL SELECT * FROM quality_rows) "
            +"SELECT kind,label,transactions,events,successes,failures,no_outcome,unknown_outcome,observing,samples,avg_ms,p95_ms,p50_ms,p99_ms FROM all_rows ORDER BY kind,label LIMIT 5001";
    }
}
