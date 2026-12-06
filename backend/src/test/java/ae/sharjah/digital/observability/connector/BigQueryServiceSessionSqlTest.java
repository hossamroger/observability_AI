package ae.sharjah.digital.observability.connector;

import ae.sharjah.digital.observability.domain.ServiceLifecycleDefinition;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Collections;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BigQueryServiceSessionSqlTest {
    @Test void separateModeDoesNotRequireTransactionOrResultKeys(){
        ServiceLifecycleDefinition d=ServiceLifecycleDefinition.sessionJourney("IOS","example_click","example_target","service_id",15);
        assertTrue(d.sessionJourney);
        assertTrue(d.allowsNumericId());
        assertTrue(d.cacheKey().startsWith("SESSION|"));
        assertThrows(IllegalArgumentException.class,()->ServiceLifecycleDefinition.sessionJourney("IOS","example_click","example_click","service_id",15));
        assertThrows(IllegalArgumentException.class,()->ServiceLifecycleDefinition.sessionJourney("IOS","example_click","example_target","service_id",7));
        assertThrows(IllegalArgumentException.class,()->ServiceLifecycleDefinition.sessionJourney("BACKEND","example_click","example_target","service_id",15));
    }
    @Test void queryExcludesAmbiguousAnchorSessionsAndUsesStrictlyLaterTarget(){
        String sql=BigQueryServiceSessionSql.sql(Collections.singletonList("example.analytics.events_20260101"));
        assertTrue(sql.contains("STRUCT(user_pseudo_id,session_values[SAFE_OFFSET(0)] AS session_id)"));
        assertTrue(sql.contains("ARRAY_LENGTH(session_values)=1 AND NOT session_bad"));
        assertTrue(sql.contains("COUNT(DISTINCT service_id) AS service_count"));
        assertTrue(sql.contains("WHEN invalid_anchors>0 THEN 'INVALID_SERVICE'"));
        assertTrue(sql.contains("WHEN service_count!=1 THEN 'MULTIPLE_SERVICES'"));
        assertTrue(sql.contains("a.quality='ELIGIBLE'"));
        assertTrue(sql.contains("t.event_timestamp>a.start_ts"));
        assertTrue(sql.contains("t.event_timestamp<a.start_ts+@followup_us"));
        assertTrue(sql.contains("start_ts+@followup_us>UNIX_MICROS(@end)"));
        assertTrue(sql.contains("SELECT kind,label,sessions,events,reached,not_reached,observing,avg_ms,p95_ms"));
        assertFalse(sql.contains("@correlation_key"));
        assertFalse(sql.contains("@success_value"));
    }
    private void row(ArrayNode rows,Object... values){
        ArrayNode fields=rows.addObject().putArray("f");
        for(Object value:values){ObjectNode field=fields.addObject();if(value==null)field.putNull("v");else field.put("v",value.toString());}
    }
    @Test void reconcilesSessionCountsAndKeepsMissingSessionEventsSeparate(){
        ArrayNode rows=new ObjectMapper().createArrayNode();
        row(rows,"SERVICE","32",10,12,6,3,1,1500,3000);
        row(rows,"QUALITY","ELIGIBLE",10,12,0,0,0,null,null);
        row(rows,"QUALITY","MULTIPLE_SERVICES",2,5,0,0,0,null,null);
        row(rows,"QUALITY","MISSING_SESSION",0,4,0,0,0,null,null);
        row(rows,"QUALITY","TARGET_MISSING_SESSION",0,1,0,0,0,null,null);
        assertEquals(5,ServiceSessionResultParser.parse(rows,true,15).size());
        assertThrows(BigQueryCollectionException.class,()->ServiceSessionResultParser.parse(rows,false,15));
        rows.remove(1);
        assertThrows(BigQueryCollectionException.class,()->ServiceSessionResultParser.parse(rows,true,15));
    }
    @Test void zeroEligibleSessionsIsValid(){
        ArrayNode rows=new ObjectMapper().createArrayNode();
        row(rows,"QUALITY","MISSING_SESSION",0,0,0,0,0,null,null);
        row(rows,"QUALITY","TARGET_MISSING_SESSION",0,0,0,0,0,null,null);
        assertEquals(2,ServiceSessionResultParser.parse(rows,true,15).size());
    }
}
