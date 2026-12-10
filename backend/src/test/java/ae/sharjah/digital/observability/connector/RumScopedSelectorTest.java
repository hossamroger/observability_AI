package ae.sharjah.digital.observability.connector;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RumScopedSelectorTest {
    private final ObjectMapper json=new ObjectMapper();
    private JsonNode descriptor(String applicationDimension, boolean os) throws Exception {
        return json.readTree("{\"metricId\":\"builtin:apps.example\",\"aggregationTypes\":[\"value\",\"percentile\"],"
            +"\"transformations\":[\"filter\"],\"dimensionDefinitions\":[{\"key\":\""+applicationDimension+"\"}"
            +(os?",{\"key\":\"os\"}":"")+"]}");
    }
    @Test void scopesWebApplication() throws Exception {
        assertEquals("builtin:apps.example:filter(eq(\"dt.entity.application\",\"APPLICATION-0123456789ABCDEF\")):value",
            RumScopedSelector.build(descriptor("dt.entity.application",false),"WEB","APPLICATION-0123456789ABCDEF","value","",""));
    }
    @Test void scopesMobileApplicationAndOperatingSystem() throws Exception {
        String result=RumScopedSelector.build(descriptor("dt.entity.device_application",true),"IOS","MOBILE_APPLICATION-0123456789ABCDEF","percentile(95)","os","iOS");
        assertTrue(result.contains("and(eq(\"dt.entity.device_application\",\"MOBILE_APPLICATION-0123456789ABCDEF\"),eq(\"os\",\"iOS\"))"));
        assertTrue(result.endsWith(":percentile(95)"));
    }
    @Test void resolvesOsEntityByName() throws Exception {
        JsonNode d=descriptor("dt.entity.device_application",true);
        ((com.fasterxml.jackson.databind.node.ObjectNode)d.path("dimensionDefinitions").get(1)).put("key","dt.entity.os");
        String selector=RumScopedSelector.build(d,"IOS","MOBILE_APPLICATION-0123456789ABCDEF","value","dt.entity.os","iOS");
        assertTrue(selector.contains("in(\"dt.entity.os\",entitySelector("));
        assertTrue(selector.contains("iOS"));
        assertThrows(IllegalArgumentException.class,()->RumScopedSelector.build(d,"IOS","MOBILE_APPLICATION-0123456789ABCDEF","value","dt.entity.os","Android"));
    }
    @Test void rejectsWebMetricInMobileWorkspace() throws Exception {
        JsonNode d=descriptor("dt.entity.device_application",true);
        ((com.fasterxml.jackson.databind.node.ObjectNode)d).put("metricId","builtin:apps.web.example");
        assertThrows(IllegalArgumentException.class,()->RumScopedSelector.build(d,"IOS","MOBILE_APPLICATION-0123456789ABCDEF","value","os","iOS"));
    }
    @Test void rejectsMissingScopeAndUnsupportedAggregation() throws Exception {
        JsonNode mobile=descriptor("dt.entity.device_application",true);
        assertThrows(IllegalArgumentException.class,()->RumScopedSelector.build(mobile,"IOS","MOBILE_APPLICATION-0123456789ABCDEF","value","os","Android"));
        assertThrows(IllegalArgumentException.class,()->RumScopedSelector.build(mobile,"IOS","MOBILE_APPLICATION-0123456789ABCDEF","value","","iOS"));
        assertThrows(IllegalArgumentException.class,()->RumScopedSelector.build(mobile,"IOS","MOBILE_APPLICATION-0123456789ABCDEF","sum","os","iOS"));
        assertThrows(IllegalArgumentException.class,()->RumScopedSelector.build(descriptor("unrelated",false),"WEB","APPLICATION-0123456789ABCDEF","value","",""));
    }
}
