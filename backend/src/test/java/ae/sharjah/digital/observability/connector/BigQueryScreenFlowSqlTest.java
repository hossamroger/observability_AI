package ae.sharjah.digital.observability.connector;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BigQueryScreenFlowSqlTest {
    @Test void queryPreservesOrderBarriersAndIndependentVersionTotals() {
        String sql=BigQueryGa4Connector.screenFlowSql(Collections.singletonList("example.analytics.events_20260101"));
        assertTrue(sql.contains("p.key='engagement_time_msec'"));
        assertTrue(sql.contains("stream_id=@android"));
        assertTrue(sql.contains("COUNT(DISTINCT raw_screen_pair)=1"));
        assertTrue(sql.contains("FROM screen_times WINDOW w AS (PARTITION BY platform,session_key ORDER BY event_timestamp)"));
        assertTrue(sql.contains("WHERE is_ordered AND next_ordered AND next_ts>event_timestamp"));
        assertTrue(sql.contains("COUNTIF(next_ts IS NULL)"));
        assertTrue(sql.contains("GROUP BY GROUPING SETS"));
        assertTrue(sql.contains("COALESCE(version,'') AS version"));
        assertTrue(sql.contains("WHERE engagement_ms>0"));
        assertTrue(sql.contains("LIMIT 5001"));
        assertFalse(sql.contains("@home_screen"));
    }

    private final ObjectMapper json=new ObjectMapper();
    private void row(ArrayNode rows,Object... values) {
        ObjectNode row=rows.addObject();
        ArrayNode fields=row.putArray("f");
        for(Object value:values) {
            ObjectNode field=fields.addObject();
            if(value==null)field.putNull("v");else field.put("v",value.toString());
        }
    }
    private ArrayNode sample(long transitions) {
        ArrayNode rows=json.createArrayNode();
        row(rows,"IOS","SCREEN","v_home","v_Home","","","",10,8,3,1,null,null,null,null,null);
        row(rows,"IOS","TRANSITION","v_home","v_Home","v_service","v_Service","",transitions,5,0,0,null,1200,800,2000,4000);
        row(rows,"IOS","ENGAGEMENT","v_home","v_Home","","","",5,4,0,0,10000,2000,null,null,null);
        row(rows,"IOS","QUALITY","unknown","","","","",12,8,1,0,null,null,null,null,null);
        return rows;
    }
    @Test void returnsValidatedAggregateRows() {
        List<Map<String,Object>> rows=ScreenFlowResultParser.parse(sample(6));
        assertEquals(4,rows.size());
        assertEquals(6L,rows.get(1).get("observations"));
        assertEquals(2000d,rows.get(1).get("p95Ms"));
        assertNull(rows.get(0).get("averageMs"));
    }
    @Test void rejectsUnreconciledPath() {
        assertThrows(BigQueryCollectionException.class,()->ScreenFlowResultParser.parse(sample(5)));
        assertThrows(BigQueryCollectionException.class,()->ScreenFlowResultParser.parse(sample(7)));
    }
    @Test void rejectsOversizedReportsRatherThanReturningTruncatedRows() {
        ArrayNode rows=json.createArrayNode();
        for(int i=0;i<5001;i++)rows.addObject();
        assertThrows(BigQueryCollectionException.class,()->ScreenFlowResultParser.parse(rows));
    }
}
