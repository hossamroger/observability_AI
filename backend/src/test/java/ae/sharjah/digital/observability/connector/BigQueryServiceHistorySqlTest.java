package ae.sharjah.digital.observability.connector;

import ae.sharjah.digital.observability.domain.ServiceUsageDefinition;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BigQueryServiceHistorySqlTest {
    @Test void historyDefinitionValidatesIdentifierAndSeparatesCacheIdentity(){
        ServiceUsageDefinition usage=new ServiceUsageDefinition("IOS","example_click","service_id");
        ServiceUsageDefinition history=ServiceUsageDefinition.history("IOS","example_click","service_id","032",300);
        assertFalse(usage.isHistory());
        assertTrue(history.isHistory());
        assertEquals("032",history.historyIdentifier);
        assertNotEquals(usage.cacheKey(),history.cacheKey());
        assertNotEquals(history.cacheKey(),ServiceUsageDefinition.history("IOS","example_click","service_id","32",300).cacheKey());
        assertNotEquals(history.cacheKey(),ServiceUsageDefinition.history("IOS","example_click","service_id","032",900).cacheKey());
        assertThrows(IllegalArgumentException.class,()->ServiceUsageDefinition.history("IOS","example_click","workflow_key","32",300));
        assertThrows(IllegalArgumentException.class,()->ServiceUsageDefinition.history("IOS","example_click","service_id","32",60));
        assertThrows(IllegalArgumentException.class,()->ServiceUsageDefinition.history("IOS","example_click","service_id",null,300));
    }
    @Test void historyReusesUsageClassificationAndDenseHalfOpenBuckets(){
        List<String> tables=Collections.singletonList("example.analytics.events_20260101");
        String usage=BigQueryServiceUsageSql.sql(tables),history=BigQueryServiceUsageSql.historySql(tables);
        for(String fragment:new String[]{"platform=@service_platform","event_name=@service_event","p.key=@service_key","environment_std",
            "event_timestamp<UNIX_MICROS(@end)","r'^[0-9]{1,12}$'","ARRAY_LENGTH(values_found)>1"}){
            assertTrue(usage.contains(fragment));
            assertTrue(history.contains(fragment));
        }
        assertFalse(usage.contains("@service_identifier"));
        assertTrue(history.contains("DIV(event_timestamp-UNIX_MICROS(@start),@service_bucket_us)"));
        assertTrue(history.contains("COUNT(DISTINCT IF(status='MATCHED' AND candidate=@service_identifier,session_key,NULL))"));
        assertTrue(history.contains("GENERATE_ARRAY(0,DIV(UNIX_MICROS(@end)-UNIX_MICROS(@start)-1,@service_bucket_us))"));
        assertTrue(history.contains("LEFT JOIN bucketed a USING(bucket)"));
    }
    private ArrayNode rows(long[]... values){
        ArrayNode rows=new ObjectMapper().createArrayNode();
        for(long[] row:values){
            ArrayNode f=rows.addObject().putArray("f");
            for(long value:row)f.addObject().put("v",Long.toString(value));
        }
        return rows;
    }
    private final Instant start=Instant.parse("2026-01-01T00:00:00Z");
    @Test void acceptsZeroBucketsAndClipsPartialFinalBucket(){
        ArrayNode rows=rows(new long[]{0,10,8,5,3,3},new long[]{1,0,0,0,0,0},new long[]{2,6,5,2,2,1});
        List<Map<String,Object>> points=ServiceHistoryResultParser.parse(rows,start,start.plusSeconds(750),300);
        assertEquals(3,points.size());
        assertEquals(0L,points.get(1).get("events"));
        assertEquals(start.plusSeconds(600).toString(),points.get(2).get("startUtc"));
        assertEquals(start.plusSeconds(750).toString(),points.get(2).get("endUtc"));
    }
    @Test void rejectsMissingDuplicateAndInconsistentBuckets(){
        assertThrows(BigQueryCollectionException.class,()->ServiceHistoryResultParser.parse(rows(new long[]{0,5,5,5,5,5}),start,start.plusSeconds(600),300));
        assertThrows(BigQueryCollectionException.class,()->ServiceHistoryResultParser.parse(rows(new long[]{0,5,5,5,5,5},new long[]{0,0,0,0,0,0}),start,start.plusSeconds(600),300));
        assertThrows(BigQueryCollectionException.class,()->ServiceHistoryResultParser.parse(rows(new long[]{0,5,4,6,1,1}),start,start.plusSeconds(300),300));
        assertThrows(BigQueryCollectionException.class,()->ServiceHistoryResultParser.parse(rows(new long[]{0,5,4,3,4,1}),start,start.plusSeconds(300),300));
    }
}
