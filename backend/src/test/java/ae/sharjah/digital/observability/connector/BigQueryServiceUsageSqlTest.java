package ae.sharjah.digital.observability.connector;

import ae.sharjah.digital.observability.domain.ServiceUsageDefinition;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BigQueryServiceUsageSqlTest {
    @Test void validatesSelectedMapping(){
        ServiceUsageDefinition d=new ServiceUsageDefinition("IOS","example_click","service_code");
        assertEquals("IOS|example_click|service_code",d.cacheKey());
        assertThrows(IllegalArgumentException.class,()->new ServiceUsageDefinition("BACKEND","example_click","service_code"));
        assertThrows(IllegalArgumentException.class,()->new ServiceUsageDefinition("WEB","example_click","email"));
        assertThrows(IllegalArgumentException.class,()->new ServiceUsageDefinition("WEB","x' OR 1=1","workflow_key"));
    }
    @Test void bindsParametersAndPreservesProductionScope(){
        String sql=BigQueryServiceUsageSql.sql(Arrays.asList("example.analytics.events_20260101","example.analytics.events_intraday_20260102"));
        assertTrue(sql.contains("p.key=@service_key"));
        assertTrue(sql.contains("event_name=@service_event"));
        assertTrue(sql.contains("platform=@service_platform"));
        assertTrue(sql.contains("stream_id=@ios"));
        assertTrue(sql.contains("environment_std"));
        assertTrue(sql.contains("ARRAY_LENGTH(values_found)>1"));
        assertTrue(sql.contains("r'^[A-Z]{2,8}-[0-9]{2,6}$'"));
        assertTrue(sql.contains("WHERE status='MATCHED'"));
        assertTrue(sql.contains("COUNT(DISTINCT session_key)"));
        assertTrue(sql.contains("LIMIT 5001"));
    }
    private final ObjectMapper json=new ObjectMapper();
    private void row(ArrayNode rows,Object... values){
        ObjectNode record=rows.addObject();
        ArrayNode fields=record.putArray("f");
        for(Object value:values)fields.addObject().put("v",value.toString());
    }
    @Test void validatesCountsAndRejectsUnreconciledResults(){
        ArrayNode rows=json.createArrayNode();
        row(rows,"TOTAL","ALL",10,6,7);
        row(rows,"QUALITY","MATCHED",7,5,5);
        row(rows,"QUALITY","MISSING",3,2,3);
        row(rows,"SERVICE","XX-001",4,3,3);
        row(rows,"SERVICE","XX-002",3,3,3);
        assertEquals(5,ServiceUsageResultParser.parse(rows,false).size());
        rows.remove(4);
        assertThrows(BigQueryCollectionException.class,()->ServiceUsageResultParser.parse(rows,false));
    }
    @Test void numericIdsAreRestrictedToExplicitServiceIdKeys(){
        assertTrue(new ServiceUsageDefinition("IOS","example_click","service_id").allowsNumericId());
        assertTrue(new ServiceUsageDefinition("ANDROID","example_click","serviceId").allowsNumericId());
        assertFalse(new ServiceUsageDefinition("WEB","example_click","application_id").allowsNumericId());
        assertFalse(new ServiceUsageDefinition("WEB","example_click","service_name").allowsNumericId());
        ArrayNode rows=json.createArrayNode();
        row(rows,"TOTAL","ALL",3,2,2);
        row(rows,"QUALITY","MATCHED",3,2,2);
        row(rows,"SERVICE","123",2,2,2);
        row(rows,"SERVICE","XX-001",1,1,1);
        assertEquals(4,ServiceUsageResultParser.parse(rows,true).size());
        assertThrows(BigQueryCollectionException.class,()->ServiceUsageResultParser.parse(rows,false));
        String sql=BigQueryServiceUsageSql.sql(Arrays.asList("example.analytics.events_20260101"));
        assertTrue(sql.contains("IF(@allow_numeric_id,CAST(p.value.int_value AS STRING),NULL)"));
        assertTrue(sql.contains("SELECT DISTINCT candidate"));
        assertTrue(sql.contains("r'^[0-9]{1,12}$'"));
        assertTrue(sql.contains("ARRAY_LENGTH(values_found)>1"));
    }

    @Test void zeroEventsAreValidButArbitraryLabelsAreNot(){
        ArrayNode empty=json.createArrayNode();
        row(empty,"TOTAL","ALL",0,0,0);
        assertEquals(1,ServiceUsageResultParser.parse(empty,false).size());
        ArrayNode invalid=json.createArrayNode();
        row(invalid,"TOTAL","ALL",1,1,1);
        row(invalid,"QUALITY","MATCHED",1,1,1);
        row(invalid,"SERVICE","private@example.test",1,1,1);
        assertThrows(BigQueryCollectionException.class,()->ServiceUsageResultParser.parse(invalid,false));
    }
}
