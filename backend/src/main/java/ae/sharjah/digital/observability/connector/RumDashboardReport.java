package ae.sharjah.digital.observability.connector;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.util.UriComponentsBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Each card is queried independently for the same fixed window. No client-supplied selectors. */
final class RumDashboardReport {
    private static final Logger LOG=LoggerFactory.getLogger(RumDashboardReport.class);
    private final RestTemplate http;
    private final ObjectMapper json;
    private final String baseUrl,token,zone;
    RumDashboardReport(RestTemplate http,ObjectMapper json,String baseUrl,String token,String zone){
        this.http=http;this.json=json;this.baseUrl=baseUrl;this.token=token;this.zone=zone;
    }
    private static final class Metric {
        final String key,id,label,aggregation,group,split;
        Metric(String key,String id,String label,String aggregation,String group,String split){
            this.key=key;this.id="builtin:apps."+id;this.label=label;this.aggregation=aggregation;this.group=group;this.split=split;
        }
    }
    private static List<Metric> definitions(boolean web){
        if(web)return Arrays.asList(
            new Metric("sessions","web.sessionCount","Sessions","value","Activity",""),
            new Metric("errors","web.countOfErrors","Reported web errors","value","Stability",""),
            new Metric("cls","web.cumulativeLayoutShift.load.browser","Load action CLS P95","percentile(95)","Experience",""));
        return Arrays.asList(
            new Metric("sessions","mobile.sessionCount","Captured sessions","value","Activity",""),
            new Metric("crashes","other.crashCount.osAndVersion-std","Crash occurrences","value","Stability",""),
            new Metric("affected","other.crashAffectedUsers.os","Estimated crash-affected users","value","Stability",""),
            new Metric("crashFree","other.crashFreeUsersRate.os","Estimated crash-free users rate","value","Stability",""),
            new Metric("errors","mobile.reportedErrorCount","Reported errors","value","Stability",""),
            new Metric("versionSessions","mobile.sessionCount","Captured sessions by version","value","Versions","App Version"),
            new Metric("versionCrashes","other.crashCount.osAndVersion-std","Crash occurrences by version","value","Versions","App Version"),
            new Metric("versionAffected","other.crashAffectedUsers.osAndVersion-std","Estimated crash-affected users by version","value","Versions","App Version"),
            new Metric("apdex","other.apdex.osAndVersion","Apdex by version","value","Experience","App Version"),
            new Metric("network","other.requestTimes.osAndVersion","Average request duration by version","avg","Network","App Version"));
    }
    Map<String,Object> load(String platform,String application,Instant start,Instant end){
        boolean web="WEB".equals(platform);
        List<Map<String,Object>> metrics=new ArrayList<>();
        Map<String,JsonNode> descriptors=new HashMap<>();
        for(Metric m:definitions(web)){
            Map<String,Object> item=new LinkedHashMap<>();
            item.put("key",m.key);item.put("label",m.label);item.put("group",m.group);item.put("metric",m.id);
            item.put("aggregation",m.aggregation);item.put("split",m.split);
            item.put("rows",Collections.emptyList());
            String phase="DESCRIPTOR";
            try{
                JsonNode d=descriptors.get(m.id);
                if(d==null){d=new RumDiscovery(http,json,baseUrl,token).descriptor(m.id);descriptors.put(m.id,d);}
                item.put("unit",d.path("unit").asText("Unknown"));
                phase="SCOPE";
                String selector=selector(d,platform,application,m.aggregation,m.split);
                item.put("selector",selector);
                phase="QUERY";
                List<Map<String,Object>> rows=query(selector,start,end,m.split);
                item.put("rows",rows);
                item.put("status",rows.stream().anyMatch(row->row.get("value")!=null)?"OK":"NO_DATA");
            }catch(IllegalArgumentException e){item.put("status","QUERY".equals(phase)?"INVALID_RESULT":"UNSUPPORTED");item.put("diagnostic",phase+": "+("SCOPE".equals(phase)?e.getMessage():"Invalid or incomplete metric response"));}
            catch(HttpStatusCodeException e){
                item.put("status",e.getRawStatusCode()==404?"UNAVAILABLE":"HTTP_"+e.getRawStatusCode());item.put("diagnostic",phase+" HTTP "+e.getRawStatusCode());
            }catch(Exception e){item.put("status","FAILED");item.put("diagnostic",phase+" failed");}
            LOG.info("event=rum_dashboard_metric platform={} metric={} status={}",platform,m.key,item.get("status"));
            metrics.add(item);
        }
        Map<String,Object> report=new LinkedHashMap<>();
        report.put("platform",platform);report.put("application",application);
        report.put("windowStartUtc",start.toString());report.put("windowEndUtc",end.toString());
        report.put("generatedAtUtc",Instant.now().toString());report.put("metrics",metrics);
        return report;
    }
    static String selector(JsonNode descriptor,String platform,String application,String aggregation,String split){
        String osKey="";
        if(!"WEB".equals(platform)){
            Set<String> keys=new LinkedHashSet<>();
            for(JsonNode d:descriptor.path("dimensionDefinitions"))keys.add(d.path("key").asText());
            if(keys.contains("dt.entity.os"))osKey="dt.entity.os";
            else{
                for(String key:keys)if(key.matches("(?i)(os|os[ _.-]?type|operating[ _.-]?system|dt\\.os\\.type)")){
                    if(!osKey.isEmpty())throw new IllegalArgumentException("Ambiguous OS dimension");
                    osKey=key;
                }
                if(osKey.isEmpty())throw new IllegalArgumentException("No supported OS dimension");
            }
        }
        String scoped=RumScopedSelector.build(descriptor,platform,application,aggregation,
            osKey,"WEB".equals(platform)?"":"IOS".equals(platform)?"iOS":"Android");
        boolean supported=false,dimension=split.isEmpty();
        for(JsonNode t:descriptor.path("transformations"))if("splitBy".equals(t.asText()))supported=true;
        for(JsonNode d:descriptor.path("dimensionDefinitions"))if(split.equals(d.path("key").asText()))dimension=true;
        if(!supported||!dimension)throw new IllegalArgumentException("Unsupported dashboard split");
        return scoped.substring(0,scoped.length()-aggregation.length()-1)+":splitBy("+
            (split.isEmpty()?"":"\""+split+"\"")+"):"+aggregation;
    }
    private List<Map<String,Object>> query(String selector,Instant start,Instant end,String split) throws Exception{
        HttpHeaders headers=new HttpHeaders();headers.set("Authorization","Api-Token "+token);
        UriComponentsBuilder uri=UriComponentsBuilder.fromHttpUrl(baseUrl+"/api/v2/metrics/query")
            .queryParam("metricSelector",selector).queryParam("from",start.toEpochMilli())
            .queryParam("to",end.toEpochMilli()).queryParam("resolution","Inf");
        if(zone!=null&&!zone.trim().isEmpty())uri.queryParam("mzSelector","mzId("+zone.trim()+")");
        String body=http.exchange(uri.build().encode().toUri(),HttpMethod.GET,new HttpEntity<Void>(headers),String.class).getBody();
        return validate(RumMetricResultParser.parse(json.readTree(body),selector),split);
    }
    static List<Map<String,Object>> validate(List<Map<String,Object>> rows,String split){
        if(split.isEmpty()&&rows.size()>1)throw new IllegalArgumentException("Expected one aggregate");
        Set<String> seen=new HashSet<>();
        for(Map<String,Object> row:rows){
            List<?> dims=(List<?>)row.get("dimensions");
            if(dims.size()!=(split.isEmpty()?0:1))throw new IllegalArgumentException("Unexpected dimensions");
            String label=split.isEmpty()?"All":dims.get(0)==null?"Unknown":dims.get(0).toString();
            if(!seen.add(label))throw new IllegalArgumentException("Duplicate dimension");
            Object v=row.get("value");
            if(v!=null&&((Number)v).doubleValue()<0)throw new IllegalArgumentException("Negative metric");
            row.put("label",label);
        }
        return rows;
    }
}
