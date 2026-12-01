package ae.sharjah.digital.observability.connector;

import ae.sharjah.digital.observability.domain.JourneyDefinition;

/** Ordered, bounded cohort. One earliest anchor per correlation group, no raw identifiers returned. */
final class BigQueryJourneySql {
    private BigQueryJourneySql() { }

    static String append(JourneyDefinition definition) {
        StringBuilder sql=new StringBuilder(", journey_events AS (SELECT user_pseudo_id, ");
        sql.append(definition.correlation.equals("TRANSACTION")?"transaction_id":"CAST(session_id AS STRING)");
        sql.append(" AS correlation_id,event_timestamp,event_name,screen_name,screen_class FROM scoped WHERE platform=@journey_platform), ");
        sql.append("stage_events AS (SELECT *,stage FROM journey_events CROSS JOIN UNNEST([");
        for(int i=0;i<definition.stages.size();i++) {
            if(i>0)sql.append(",");
            sql.append("STRUCT(").append(i).append(" AS idx,@kind").append(i).append(" AS kind,@label").append(i).append(" AS label)");
        }
        sql.append("]) stage WHERE (stage.kind='EVENT' AND event_name=stage.label) ")
            .append("OR (stage.kind='SCREEN' AND event_name='screen_view' AND screen_name=stage.label) ")
            .append("OR (stage.kind='CLASS' AND event_name='screen_view' AND screen_class=stage.label)), ")
            .append("coverage AS (SELECT stage.idx AS idx,COUNT(*) AS observed_events, ")
            .append("COUNTIF(user_pseudo_id IS NOT NULL AND correlation_id IS NOT NULL) AS keyed_events FROM stage_events GROUP BY idx), ")
            .append("grouped AS (SELECT user_pseudo_id,correlation_id,ARRAY_AGG(STRUCT(stage.idx AS idx,event_timestamp AS ts)) AS events ")
            .append("FROM stage_events WHERE user_pseudo_id IS NOT NULL AND correlation_id IS NOT NULL GROUP BY user_pseudo_id,correlation_id), ")
            .append("anchors AS (SELECT *, (SELECT MIN(e.ts) FROM UNNEST(events) e WHERE e.idx=0) AS t0 FROM grouped), ")
            .append("eligible AS (SELECT * FROM anchors WHERE t0 IS NOT NULL AND t0 < UNIX_MICROS(@end)-@followup_us)");
        String previous="eligible";
        for(int i=1;i<definition.stages.size();i++) {
            String next="step"+i;
            sql.append(", ").append(next).append(" AS (SELECT *, (SELECT MIN(e.ts) FROM UNNEST(events) e WHERE e.idx=")
                .append(i).append(" AND e.ts>t").append(i-1).append(" AND e.ts<=t0+@followup_us) AS t").append(i)
                .append(" FROM ").append(previous).append(")");
            previous=next;
        }
        sql.append(", durations AS (");
        for(int i=0;i<definition.stages.size();i++) {
            if(i>0)sql.append(" UNION ALL ");
            sql.append("SELECT ").append(i).append(" AS idx,t").append(i).append(" AS reached_at,");
            sql.append(i==0?"CAST(NULL AS FLOAT64)":"(t"+i+"-t"+(i-1)+")/1000.0").append(" AS duration_ms,").append(i==0?"CAST(NULL AS FLOAT64)":"(t"+i+"-t0)/1000.0").append(" AS elapsed_ms FROM ").append(previous);
        }
        sql.append("), stats AS (SELECT idx,COUNT(reached_at) AS reached,AVG(duration_ms) AS average_ms,")
            .append("APPROX_QUANTILES(duration_ms,100) AS quantiles, AVG(elapsed_ms) AS elapsed_average_ms, APPROX_QUANTILES(elapsed_ms,100) AS elapsed_quantiles FROM durations GROUP BY idx) ")
            .append("SELECT idx,COALESCE(reached,0),COALESCE(observed_events,0),COALESCE(keyed_events,0),average_ms,")
            .append("quantiles[SAFE_OFFSET(50)],quantiles[SAFE_OFFSET(95)],quantiles[SAFE_OFFSET(99)], elapsed_average_ms, ")
            .append("elapsed_quantiles[SAFE_OFFSET(50)],elapsed_quantiles[SAFE_OFFSET(95)],elapsed_quantiles[SAFE_OFFSET(99)] ")
            .append("FROM UNNEST(GENERATE_ARRAY(0,").append(definition.stages.size()-1)
            .append(")) idx LEFT JOIN stats USING(idx) LEFT JOIN coverage USING(idx) ORDER BY idx");
        return sql.toString();
    }
}
