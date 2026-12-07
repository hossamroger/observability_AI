package ae.sharjah.digital.observability.connector;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.time.Instant;
import org.springframework.http.*;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

/** Read-only metadata; no user sessions or arbitrary metric queries. */
final class RumDiscovery {
    private final RestTemplate http;
    private final ObjectMapper json;
    private final String baseUrl, token;
    RumDiscovery(RestTemplate http,ObjectMapper json,String baseUrl,String token){
        this.http=http;this.json=json;this.baseUrl=baseUrl;this.token=token;
    }
    Map<String,Object> discover() throws Exception {
        List<JsonNode> metrics=pages("/api/v2/metrics","metrics",
            "metricSelector","builtin:apps.*","fields","displayName,unit,aggregationTypes,defaultAggregation,dimensionDefinitions");
        List<Map<String,Object>> descriptors=new ArrayList<>();
        for(JsonNode metric:metrics){
            String id=metric.path("metricId").asText();
            if(!id.matches("builtin:apps\\.[A-Za-z0-9_.-]+"))continue;
            Map<String,Object> row=new LinkedHashMap<>();
            row.put("id",id);row.put("name",metric.path("displayName").asText(id));
            row.put("unit",metric.path("unit").asText("Unknown"));
            row.put("aggregations",metric.path("aggregationTypes"));
            row.put("defaultAggregation",metric.path("defaultAggregation"));
            row.put("dimensions",metric.path("dimensionDefinitions"));
            descriptors.add(row);
        }
        List<Map<String,String>> applications=new ArrayList<>();
        for(String type:Arrays.asList("APPLICATION","MOBILE_APPLICATION")){
            for(JsonNode entity:pages("/api/v2/entities","entities","entitySelector","type("+type+")","from","now-7d")){
                String id=entity.path("entityId").asText();
                if(!id.matches(type+"-[A-Fa-f0-9]{16}"))continue;
                Map<String,String> app=new LinkedHashMap<>();
                app.put("id",id);app.put("name",entity.path("displayName").asText(id));app.put("type",type);
                applications.add(app);
            }
        }
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("metrics",descriptors);result.put("applications",applications);result.put("generatedAtUtc",Instant.now().toString());
        return result;
    }
    JsonNode descriptor(String metric) throws Exception {
        if(!metric.matches("builtin:apps\\.[A-Za-z0-9_.-]+"))throw new IllegalArgumentException("Invalid metric");
        HttpHeaders headers=new HttpHeaders();headers.set("Authorization","Api-Token "+token);
        java.net.URI uri=UriComponentsBuilder.fromHttpUrl(baseUrl+"/api/v2/metrics").pathSegment(metric).build().encode().toUri();
        JsonNode result=json.readTree(http.exchange(uri,HttpMethod.GET,new HttpEntity<Void>(headers),String.class).getBody());
        if(!metric.equals(result.path("metricId").asText())||!result.path("dimensionDefinitions").isArray())
            throw new IllegalArgumentException("Missing descriptor dimensions");
        return result;
    }
    private List<JsonNode> pages(String path,String field,String... params) throws Exception {
        List<JsonNode> result=new ArrayList<>();
        String cursor=null;Set<String> seen=new HashSet<>();
        HttpHeaders headers=new HttpHeaders();headers.set("Authorization","Api-Token "+token);
        for(int page=0;page<10;page++){
            UriComponentsBuilder uri=UriComponentsBuilder.fromHttpUrl(baseUrl+path);
            if(cursor==null){
                uri.queryParam("pageSize",100);
                for(int i=0;i<params.length;i+=2)uri.queryParam(params[i],params[i+1]);
            }else uri.queryParam("nextPageKey",cursor);
            JsonNode root=json.readTree(http.exchange(uri.build().encode().toUri(),HttpMethod.GET,new HttpEntity<Void>(headers),String.class).getBody());
            if(!root.path(field).isArray())throw new IllegalStateException("Invalid discovery result");
            for(JsonNode item:root.path(field))result.add(item);
            cursor=root.path("nextPageKey").isNull()?"":root.path("nextPageKey").asText("");
            if(cursor.isEmpty())return result;
            if(!seen.add(cursor))throw new IllegalStateException("Repeated discovery cursor");
        }
        throw new IllegalStateException("Discovery page limit exceeded");
    }
}
