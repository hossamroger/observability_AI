package ae.sharjah.digital.observability.connector;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class RumDashboardReportTest {
    private final ObjectMapper json=new ObjectMapper();
    private JsonNode descriptor() throws Exception {
        return json.readTree("{\"metricId\":\"builtin:apps.mobile.sessionCount\",\"aggregationTypes\":[\"value\"],\"transformations\":[\"filter\",\"splitBy\"],\"dimensionDefinitions\":[{\"key\":\"dt.entity.mobile_application\"},{\"key\":\"dt.entity.os\"},{\"key\":\"App Version\"}]}");
    }
    @Test void retainsScopeBeforeAggregation() throws Exception{
        String app="MOBILE_APPLICATION-0123456789ABCDEF";
        String total=RumDashboardReport.selector(descriptor(),"IOS",app,"value","");
        assertTrue(total.contains(app));assertTrue(total.contains("iOS"));assertTrue(total.endsWith(":splitBy():value"));
        assertTrue(RumDashboardReport.selector(descriptor(),"IOS",app,"value","App Version").endsWith(":splitBy(\"App Version\"):value"));
        assertThrows(IllegalArgumentException.class,()->RumDashboardReport.selector(descriptor(),"IOS",app,"value","Wrong"));
    }
    @Test void supportsLiteralOsDimensionWhenDeclared() throws Exception {
        JsonNode d=descriptor();
        ((com.fasterxml.jackson.databind.node.ObjectNode)d.path("dimensionDefinitions").get(1)).put("key","OS");
        String selector=RumDashboardReport.selector(d,"IOS","MOBILE_APPLICATION-0123456789ABCDEF","value","");
        assertTrue(selector.contains("eq(\"OS\",\"iOS\")"));
        ((com.fasterxml.jackson.databind.node.ObjectNode)d.path("dimensionDefinitions").get(1)).put("key","Unknown");
        assertThrows(IllegalArgumentException.class,()->RumDashboardReport.selector(d,"IOS","MOBILE_APPLICATION-0123456789ABCDEF","value",""));
    }
    private Map<String,Object> row(List<String> dims,Double value){
        Map<String,Object> row=new HashMap<>();row.put("dimensions",dims);row.put("value",value);return row;
    }
    @Test void distinguishesZeroAndMissingAndRejectsDuplicateSeries(){
        Map<String,Object> zero=row(Collections.emptyList(),0.0);
        assertEquals(0.0,RumDashboardReport.validate(Collections.singletonList(zero),"").get(0).get("value"));
        assertNull(RumDashboardReport.validate(Collections.singletonList(row(Collections.emptyList(),null)),"").get(0).get("value"));
        assertThrows(IllegalArgumentException.class,()->RumDashboardReport.validate(Arrays.asList(row(Arrays.asList("v1"),1.0),row(Arrays.asList("v1"),2.0)),"App Version"));
        assertThrows(IllegalArgumentException.class,()->RumDashboardReport.validate(Collections.singletonList(row(Arrays.asList("v1"),1.0)),""));
    }
}
