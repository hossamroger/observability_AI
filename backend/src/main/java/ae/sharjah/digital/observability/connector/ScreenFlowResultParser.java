package ae.sharjah.digital.observability.connector;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Validate bounded aggregate results before returning them to the client. */
final class ScreenFlowResultParser {
    private ScreenFlowResultParser() { }
    static List<Map<String,Object>> parse(JsonNode rows) {
        if(rows.size()>5000) throw new BigQueryCollectionException(BigQueryCollectionException.Category.PAGINATED_RESULT);
        List<Map<String,Object>> result=new ArrayList<>();
        Set<String> keys=new HashSet<>();
        String[] labels={"platform","kind","label","detail","nextLabel","nextDetail","version"};
        String[] counts={"observations","sessions","terminal","blocked"};
        String[] timings={"totalMs","averageMs","p50Ms","p95Ms","p99Ms"};
        for(JsonNode row:rows) {
            JsonNode f=row.path("f");
            require(f.size()==16);
            Map<String,Object> item=new LinkedHashMap<>();
            StringBuilder key=new StringBuilder();
            for(int i=0;i<labels.length;i++){
                String value=f.path(i).path("v").asText();
                if(i==0)require(value.matches("ANDROID|IOS"));
                else if(i==1)require(value.matches("SCREEN|TRANSITION|ENGAGEMENT|QUALITY|MISSING_KEY"));
                else require(value.matches("unknown|v_[A-Za-z0-9_.$+-]{1,64}")||(i>=3&&value.isEmpty()));
                item.put(labels[i],value);key.append(value).append('|');
            }
            require(keys.add(key.toString()));
            for(int i=0;i<counts.length;i++){
                long value=Long.parseLong(f.path(i+7).path("v").asText());
                require(value>=0);item.put(counts[i],value);
            }
            long n=(Long)item.get("observations"), sessions=(Long)item.get("sessions"),
                    terminal=(Long)item.get("terminal"),blocked=(Long)item.get("blocked");
            require(n>0&&sessions<=n&&terminal<=n&&blocked<=n-terminal);
            for(int i=0;i<timings.length;i++){
                JsonNode value=f.path(i+11).path("v");
                if(value.isNull())item.put(timings[i],null);
                else{
                    double v=Double.parseDouble(value.asText());
                    require(Double.isFinite(v)&&v>=0);item.put(timings[i],v);
                }
            }
            String kind=(String)item.get("kind");
            if(kind.equals("TRANSITION")){
                require(sessions>0&&terminal==0&&blocked==0&&item.get("totalMs")==null
                        &&item.get("averageMs")!=null&&item.get("p50Ms")!=null&&item.get("p95Ms")!=null&&item.get("p99Ms")!=null
                        &&!item.get("nextLabel").equals("")&&!item.get("nextDetail").equals(""));
                require((Double)item.get("p50Ms")<=(Double)item.get("p95Ms")&&(Double)item.get("p95Ms")<=(Double)item.get("p99Ms"));
            }else{
                require(item.get("nextLabel").equals("")&&item.get("nextDetail").equals(""));
                require(item.get("p50Ms")==null&&item.get("p95Ms")==null&&item.get("p99Ms")==null);
                if(kind.equals("ENGAGEMENT"))require(item.get("totalMs")!=null&&item.get("averageMs")!=null&&terminal==0&&blocked==0);
                else require(item.get("totalMs")==null&&item.get("averageMs")==null);
            }
            result.add(item);
        }
        reconcile(result);
        return result;
    }
    private static void reconcile(List<Map<String,Object>> rows) {
        Map<String,Long> remaining=new LinkedHashMap<>();
        for(Map<String,Object> row:rows) {
            if("SCREEN".equals(row.get("kind"))) {
                String key=screenKey(row);
                require(!remaining.containsKey(key));
                remaining.put(key,(Long)row.get("observations")-(Long)row.get("terminal")-(Long)row.get("blocked"));
            }
        }
        for(Map<String,Object> row:rows) {
            if("TRANSITION".equals(row.get("kind"))) {
                String key=screenKey(row);
                require(remaining.containsKey(key));
                long count=remaining.get(key)-(Long)row.get("observations");
                require(count>=0);remaining.put(key,count);
            }
        }
        for(long value:remaining.values()) require(value==0);
    }
    private static String screenKey(Map<String,Object> row) {
        return row.get("platform")+"|"+row.get("label")+"|"+row.get("detail")+"|"+row.get("version");
    }
    private static void require(boolean condition){
        if(!condition)throw new BigQueryCollectionException(BigQueryCollectionException.Category.INVALID_RESULT);
    }
}
