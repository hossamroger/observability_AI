package ae.sharjah.digital.observability.connector;

import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BigQueryExplorerSqlTest {
    @Test void discoveryUsesProductionScopeAndAllObservedEventTypes() {
        String sql=BigQueryGa4Connector.explorerSql(Arrays.asList(
                "example.analytics.events_20260101","example.analytics.events_intraday_20260102"));
        assertTrue(sql.contains("FROM `example.analytics.events_20260101`"));
        assertTrue(sql.contains("FROM `example.analytics.events_intraday_20260102`"));
        assertEquals(2,sql.split("stream_id=@android",-1).length-1);
        assertEquals(2,sql.split("environment_std",-1).length-1);
        assertTrue(sql.contains("event_rows AS"));
        assertTrue(sql.contains("screen_rows AS"));
        assertTrue(sql.contains("screen_totals AS"));
        assertTrue(sql.contains("parameter_rows AS"));
        assertTrue(sql.contains("COUNT(DISTINCT session_key)"));
        assertTrue(sql.contains("ARRAY(SELECT DISTINCT p.key FROM UNNEST(event_params) p)"));
        assertTrue(sql.contains("LIMIT 5001"));
        assertTrue(sql.contains("SELECT platform,kind,label,detail,version,events,sessions,users FROM all_rows"));
        assertFalse(sql.contains("@home_screen"));
        assertFalse(sql.contains("session_journeys AS"));
    }
}
