package ae.sharjah.digital.observability.connector;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;

final class RumMetricResultParser {
    private RumMetricResultParser() {}
    static List<Map<String,Object>> parse(JsonNode root,String selector) {
        if(root==null||!root.path("result").isArray()||root.hasNonNull("nextPageKey"))
            throw new IllegalArgumentException("Invalid or paginated RUM result");
        List<Map<String,Object>> rows=new ArrayList<>();
        for(JsonNode metric:root.path("result")){
            if(!metric.path("metricId").isTextual()||!metric.path("data").isArray()
                ||(metric.path("warnings").isArray()&&metric.path("warnings").size()>0))
                throw new IllegalArgumentException("Incomplete RUM metric result");
            for(JsonNode data:metric.path("data")){
                JsonNode values=data.path("values"), timestamps=data.path("timestamps");
                if(!values.isArray()||values.size()!=1||!timestamps.isArray()||timestamps.size()!=1||!timestamps.get(0).isIntegralNumber())
                    throw new IllegalArgumentException("Expected one aggregate");
                JsonNode value=values.get(0);
                if(!value.isNull()&&(!value.isNumber()||!Double.isFinite(value.asDouble())))
                    throw new IllegalArgumentException("Invalid aggregate");
                if(!data.path("dimensions").isArray())throw new IllegalArgumentException("Missing dimensions");
                List<String> dimensions=new ArrayList<>();
                for(JsonNode dimension:data.path("dimensions")){
                    if(dimension.isNull())dimensions.add(null);
                    else if(dimension.isTextual()&&dimension.asText().length()<=512)dimensions.add(dimension.asText());
                    else throw new IllegalArgumentException("Invalid dimension");
                }
                Map<String,Object> row=new LinkedHashMap<>();
                row.put("selector",selector);row.put("metric",metric.path("metricId").asText());
                row.put("dimensions",dimensions);row.put("value",value.isNull()?null:value.asDouble());
                rows.add(row);
                if(rows.size()>250)throw new IllegalArgumentException("Too many RUM series");
            }
        }
        return rows;
    }
}
