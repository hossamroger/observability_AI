package ae.sharjah.digital.observability.connector;

import ae.sharjah.digital.observability.domain.ServiceLifecycleDefinition;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Arrays;
import java.util.Collections;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BigQueryServiceLifecycleSqlTest {
    private ServiceLifecycleDefinition definition(String start,String end,String correlation,String success,String failure,String filterKey,String filterValue){
        return new ServiceLifecycleDefinition("WEB",start,end,"workflow_key",correlation,"action_result",success,failure,filterKey,filterValue,15);
    }
    @Test void requiresExplicitDistinctEventsAndRestrictedKeys(){
        assertThrows(IllegalArgumentException.class,()->definition("example_start","example_start","application_id","success","failed","",""));
        assertThrows(IllegalArgumentException.class,()->definition("example_start","example_end","user_id","success","failed","",""));
        assertThrows(IllegalArgumentException.class,()->definition("example_start","example_end","application_id","success","SUCCESS","",""));
        assertThrows(IllegalArgumentException.class,()->definition("example_start","example_end","application_id","success","failed","email","sample"));
        assertThrows(IllegalArgumentException.class,()->definition("example_start","example_end","application_id","success","failed","action_type",""));
        assertNotEquals(definition("example_start","example_end","application_id","success","failed","action_type","submit").cacheKey(),
                definition("example_start","example_end","application_id","success","failed","action_type","complete").cacheKey());
    }
    @Test void supportsExplicitPaymentAttemptDefinitions(){
        ServiceLifecycleDefinition payment=new ServiceLifecycleDefinition("IOS","payment_start","payment_result","service_id",
            "payment_attempt_id","payment_status","success","failure","payment_method","apple_pay",15);
        assertEquals("payment_attempt_id",payment.correlationKey);
        assertEquals("payment_method",payment.filterKey);
        assertTrue(payment.allowsNumericId());
    }
    @Test void queryUsesStrictCorrelationAndHalfOpenFollowup(){
        String sql=BigQueryServiceLifecycleSql.sql(Arrays.asList("example.analytics.events_20260101","example.analytics.events_intraday_20260102"));
        assertTrue(sql.contains("platform=@service_platform"));
        assertTrue(sql.contains("event_name IN (@start_event,@outcome_event)"));
        assertTrue(sql.contains("p.key=@correlation_key"));
        assertTrue(sql.contains("HAVING COUNT(DISTINCT service_id)>1"));
        assertTrue(sql.contains("MIN(event_timestamp) AS start_ts"));
        assertTrue(sql.contains("t.service_id=s.service_id AND t.correlation_id=s.correlation_id"));
        assertTrue(sql.contains("t.event_timestamp<s.start_ts+@followup_us"));
        assertTrue(sql.contains("start_ts+@followup_us>UNIX_MICROS(@end)"));
        assertTrue(sql.contains("WHEN last_signal.ts=start_ts THEN 'AMBIGUOUS'"));
        assertTrue(sql.contains("COUNT(DISTINCT outcome)=1"));
        assertTrue(sql.contains("ORDER BY t.event_timestamp DESC LIMIT 1"));
        assertTrue(sql.contains("SELECT kind,label,transactions,events,successes,failures,no_outcome,unknown_outcome,observing,samples,avg_ms,p95_ms,p50_ms,p99_ms"));
        assertTrue(sql.contains("LIMIT 5001"));
    }
    private final ObjectMapper json=new ObjectMapper();
    private void row(ArrayNode rows,Object... values){
        ArrayNode f=rows.addObject().putArray("f");
        for(Object value:values){ObjectNode field=f.addObject();if(value==null)field.putNull("v");else field.put("v",value.toString());}
    }
    @Test void reconcilesOutcomeCategoriesAndRepeatedStarts(){
        ArrayNode rows=json.createArrayNode();
        row(rows,"SERVICE","XX-001",10,12,3,2,2,1,2,3,1000,2000,800,2500);
        row(rows,"QUALITY","START_ELIGIBLE",0,12,0,0,0,0,0,0,null,null,null,null);
        row(rows,"QUALITY","START_INVALID_CORRELATION",0,4,0,0,0,0,0,0,null,null,null,null);
        assertEquals(3,ServiceLifecycleResultParser.parse(rows,false,15).size());
        rows.remove(1);
        assertThrows(BigQueryCollectionException.class,()->ServiceLifecycleResultParser.parse(rows,false,15));
    }
    @Test void rejectsUnorderedPercentiles(){
        ArrayNode rows=json.createArrayNode();
        row(rows,"SERVICE","XX-001",1,1,1,0,0,0,0,1,1000,2000,3000,4000);
        row(rows,"QUALITY","START_ELIGIBLE",0,1,0,0,0,0,0,0,null,null,null,null);
        assertThrows(BigQueryCollectionException.class,()->ServiceLifecycleResultParser.parse(rows,false,15));
    }
    @Test void rejectsUnreconciledOutcomesAndUnsupportedIdentifiers(){
        ArrayNode invalid=json.createArrayNode();
        row(invalid,"SERVICE","XX-001",5,5,3,1,0,0,0,3,1000,2000,800,2500);
        assertThrows(BigQueryCollectionException.class,()->ServiceLifecycleResultParser.parse(invalid,false,15));
        ArrayNode numeric=json.createArrayNode();
        row(numeric,"SERVICE","123",1,1,0,0,0,0,1,0,null,null,null,null);
        row(numeric,"QUALITY","START_ELIGIBLE",0,1,0,0,0,0,0,0,null,null,null,null);
        assertEquals(2,ServiceLifecycleResultParser.parse(numeric,true,15).size());
        assertThrows(BigQueryCollectionException.class,()->ServiceLifecycleResultParser.parse(numeric,false,15));
        assertEquals(Collections.emptyList(),ServiceLifecycleResultParser.parse(json.createArrayNode(),false,15));
    }
}
