package ae.sharjah.digital.observability.connector;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;

final class RumScopedSelector {
    private RumScopedSelector(){}
    static String build(JsonNode descriptor,String platform,String application,String aggregation,String osKey,String osValue){
        String metric=descriptor.path("metricId").asText();
        boolean web="WEB".equals(platform);
        if(!platform.matches("WEB|ANDROID|IOS")||!metric.matches("builtin:apps\\.[A-Za-z0-9_.-]+")
            ||!application.matches((web?"APPLICATION":"MOBILE_APPLICATION")+"-[A-Fa-f0-9]{16}")
            ||!aggregation.matches("auto|value|avg|min|max|sum|count|median|percentile\\((50|95|99)\\)"))
            throw new IllegalArgumentException("Invalid report selection");
        if(metric.startsWith("builtin:apps.web.")&&!web || (metric.startsWith("builtin:apps.mobile.")||metric.startsWith("builtin:apps.other."))&&web)
            throw new IllegalArgumentException("Metric is incompatible with selected platform");
        Set<String> dimensions=new HashSet<>(),aggregations=new HashSet<>(),transforms=new HashSet<>();
        for(JsonNode d:descriptor.path("dimensionDefinitions"))dimensions.add(d.path("key").asText());
        for(JsonNode a:descriptor.path("aggregationTypes"))aggregations.add(a.asText());
        for(JsonNode a:descriptor.path("transformations"))transforms.add(a.asText());
        if(!aggregations.contains(aggregation.startsWith("percentile(")?"percentile":aggregation)||!transforms.contains("filter"))
            throw new IllegalArgumentException("Unsupported aggregation or filter");
        String appKey=web?"dt.entity.application":dimensions.contains("dt.entity.device_application")?"dt.entity.device_application":"dt.entity.mobile_application";
        if(!dimensions.contains(appKey))throw new IllegalArgumentException("No application dimension");
        String filter="eq("+quote(appKey)+","+quote(application)+")";
        if(!web){
            if("dt.entity.os".equals(osKey)&&dimensions.contains(osKey)){
                String expected="IOS".equals(platform)?"iOS":"Android";
                if(!expected.equals(osValue))throw new IllegalArgumentException("Operating system mismatch");
                String entitySelector="type("+quote("OS")+"),entityName.equals("+quote(expected)+")";
                filter="and("+filter+",in("+quote(osKey)+",entitySelector("+quote(entitySelector)+")))";
            }else{
            if(!dimensions.contains(osKey)||!osKey.matches("(?i)(os|os[ _.-]?type|operating[ _.-]?system|dt\\.os\\.type)")
                ||!osValue.equalsIgnoreCase("IOS".equals(platform)?"iOS":"Android"))
                throw new IllegalArgumentException("Verified operating system dimension required");
            filter="and("+filter+",eq("+quote(osKey)+","+quote(osValue)+"))";
            }
        }
        return metric+":filter("+filter+"):"+aggregation;
    }
    private static String quote(String value){return "\""+value.replace("~","~~").replace("\"","~\"")+"\"";}
}
