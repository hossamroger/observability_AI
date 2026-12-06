package ae.sharjah.digital.observability.connector;

import java.util.ArrayList;
import java.util.List;

/** An explicit event/key pair. Only supported service identifiers leave the query; no arbitrary parameter values. */
final class BigQueryServiceUsageSql {
    private BigQueryServiceUsageSql(){}
    private static String classified(List<String> tables,boolean history) {
        if(tables.isEmpty())throw new IllegalArgumentException("Missing export tables");
        List<String> selections=new ArrayList<>();
        for(String table:tables) selections.add("SELECT "+(history?"event_timestamp, ":"")+"user_pseudo_id, "
            + "(SELECT MAX(p.value.int_value) FROM UNNEST(event_params) p WHERE p.key='ga_session_id') AS session_id, "
            + "ARRAY(SELECT DISTINCT candidate FROM UNNEST(event_params) p CROSS JOIN UNNEST([NULLIF(TRIM(p.value.string_value),''),IF(@allow_numeric_id,CAST(p.value.int_value AS STRING),NULL)]) AS candidate WHERE p.key=@service_key AND candidate IS NOT NULL) AS values_found, "
            + "EXISTS(SELECT 1 FROM UNNEST(event_params) p WHERE p.key=@service_key AND ((NOT @allow_numeric_id AND p.value.int_value IS NOT NULL) OR p.value.float_value IS NOT NULL OR p.value.double_value IS NOT NULL)) AS unsupported_type "
            + "FROM `"+table+"` WHERE event_timestamp>=UNIX_MICROS(@start) AND event_timestamp<UNIX_MICROS(@end) "
            + "AND platform=@service_platform AND event_name=@service_event "
            + "AND ((platform='WEB' AND stream_id=@web) OR (platform='ANDROID' AND stream_id=@android) OR (platform='IOS' AND stream_id=@ios)) "
            + "AND NOT EXISTS (SELECT 1 FROM UNNEST(event_params) p WHERE p.key IN ('environment','environment_std') "
            + "AND p.value.string_value IS NOT NULL AND LOWER(TRIM(p.value.string_value)) NOT IN ('prd','production'))");
        return "WITH scoped AS ("+String.join(" UNION ALL ",selections)+"), classified AS (SELECT "+(history?"event_timestamp, ":"")+"user_pseudo_id, "
            + "IF(user_pseudo_id IS NOT NULL AND session_id IS NOT NULL,TO_JSON_STRING(STRUCT(user_pseudo_id,session_id)),NULL) AS session_key, "
            + "CASE WHEN ARRAY_LENGTH(values_found)>1 OR (ARRAY_LENGTH(values_found)>0 AND unsupported_type) THEN 'AMBIGUOUS' "
            + "WHEN unsupported_type THEN 'UNSUPPORTED' WHEN ARRAY_LENGTH(values_found)=0 THEN 'MISSING' "
            + "WHEN REGEXP_CONTAINS(values_found[SAFE_OFFSET(0)],r'^[A-Z]{2,8}-[0-9]{2,6}$') OR (@allow_numeric_id AND REGEXP_CONTAINS(values_found[SAFE_OFFSET(0)],r'^[0-9]{1,12}$')) THEN 'MATCHED' ELSE 'UNSUPPORTED' END AS status, "
            + "values_found[SAFE_OFFSET(0)] AS candidate FROM scoped)";
    }

    static String sql(List<String> tables){
        return classified(tables,false)+", service_rows AS (SELECT 'SERVICE' AS kind,candidate AS label,COUNT(*) AS events,COUNT(DISTINCT session_key) AS sessions,COUNT(DISTINCT user_pseudo_id) AS users "
            + "FROM classified WHERE status='MATCHED' GROUP BY candidate), "
            + "quality_rows AS (SELECT 'QUALITY' AS kind,status AS label,COUNT(*) AS events,COUNT(DISTINCT session_key) AS sessions,COUNT(DISTINCT user_pseudo_id) AS users FROM classified GROUP BY status), "
            + "total_row AS (SELECT 'TOTAL' AS kind,'ALL' AS label,COUNT(*) AS events,COUNT(DISTINCT session_key) AS sessions,COUNT(DISTINCT user_pseudo_id) AS users FROM classified), "
            + "all_rows AS (SELECT * FROM total_row UNION ALL SELECT * FROM quality_rows UNION ALL SELECT * FROM service_rows) "
            + "SELECT kind,label,events,sessions,users FROM all_rows ORDER BY kind,events DESC,label LIMIT 5001";
    }

    /** Window-relative dense buckets; all counts describe observed export events only. */
    static String historySql(List<String> tables){
        return classified(tables,true)+", bucketed AS (SELECT DIV(event_timestamp-UNIX_MICROS(@start),@service_bucket_us) AS bucket, "
            +"COUNT(*) AS total_events,COUNTIF(status='MATCHED') AS matched_events, "
            +"COUNTIF(status='MATCHED' AND candidate=@service_identifier) AS service_events, "
            +"COUNT(DISTINCT IF(status='MATCHED' AND candidate=@service_identifier,session_key,NULL)) AS sessions, "
            +"COUNT(DISTINCT IF(status='MATCHED' AND candidate=@service_identifier,user_pseudo_id,NULL)) AS users "
            +"FROM classified GROUP BY bucket), "
            +"buckets AS (SELECT bucket FROM UNNEST(GENERATE_ARRAY(0,DIV(UNIX_MICROS(@end)-UNIX_MICROS(@start)-1,@service_bucket_us))) AS bucket) "
            +"SELECT b.bucket,COALESCE(a.total_events,0),COALESCE(a.matched_events,0),COALESCE(a.service_events,0), "
            +"COALESCE(a.sessions,0),COALESCE(a.users,0) FROM buckets b LEFT JOIN bucketed a USING(bucket) ORDER BY b.bucket";
    }

}
