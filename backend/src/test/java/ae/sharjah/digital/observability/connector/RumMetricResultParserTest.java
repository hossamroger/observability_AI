package ae.sharjah.digital.observability.connector;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class RumMetricResultParserTest {
    private final ObjectMapper json=new ObjectMapper();
    @Test void preservesZeroAndNull() throws Exception {
        String body="{\"result\":[{\"metricId\":\"example\",\"data\":[{\"dimensions\":[\"app\"],\"timestamps\":[123],\"values\":[0]},{\"dimensions\":[\"other\"],\"timestamps\":[123],\"values\":[null]}]}]}";
        java.util.List<java.util.Map<String,Object>> rows=RumMetricResultParser.parse(json.readTree(body),"builtin:apps.example");
        assertEquals(0.0,rows.get(0).get("value"));
        assertNull(rows.get(1).get("value"));
    }
    @Test void rejectsPaginationAndMultipleBuckets() throws Exception {
        assertThrows(IllegalArgumentException.class,()->RumMetricResultParser.parse(json.readTree("{\"result\":[],\"nextPageKey\":\"next\"}"),"example"));
        assertThrows(IllegalArgumentException.class,()->RumMetricResultParser.parse(json.readTree("{\"result\":[{\"metricId\":\"example\",\"data\":[{\"dimensions\":[],\"timestamps\":[1,2],\"values\":[1,2]}]}]}"),"example"));
    }
}
