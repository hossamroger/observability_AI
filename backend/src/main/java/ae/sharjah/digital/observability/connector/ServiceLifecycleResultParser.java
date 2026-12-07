package ae.sharjah.digital.observability.connector;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;

final class ServiceLifecycleResultParser {
    private ServiceLifecycleResultParser(){}
    static List<Map<String,Object>> parse(JsonNode rows,boolean numeric,int followupMinutes){
        if(rows.isMissingNode()||rows.isNull())return Collections.emptyList();
        require(rows.isArray());
        if(rows.size()>5000)throw new BigQueryCollectionException(BigQueryCollectionException.Category.PAGINATED_RESULT);
        List<Map<String,Object>> result=new ArrayList<>();
        Set<String> keys=new HashSet<>();long eligible=0,startEvents=0;
        for(JsonNode row:rows){
            JsonNode f=row.path("f");require(f.size()==14);
            String kind=f.path(0).path("v").asText(),label=f.path(1).path("v").asText();
            require(keys.add(kind+"|"+label));
            String[] fields={"transactions","events","successes","failures","noOutcome","unknownOutcome","observing","samples"};
            long[] counts=new long[8];
            Map<String,Object> item=new LinkedHashMap<>();item.put("kind",kind);item.put("label",label);
            for(int i=0;i<counts.length;i++){
                counts[i]=Long.parseLong(f.path(i+2).path("v").asText());require(counts[i]>=0);item.put(fields[i],counts[i]);
            }
            if("SERVICE".equals(kind)){
                require((label.matches("[A-Z]{2,8}-[0-9]{2,6}")||(numeric&&label.matches("[0-9]{1,12}")))&&counts[0]>0&&counts[1]>=counts[0]);
                require(counts[0]==counts[2]+counts[3]+counts[4]+counts[5]+counts[6]&&counts[7]==counts[2]);startEvents+=counts[1];
            }else{
                require("QUALITY".equals(kind)&&label.matches("(START|OUTCOME)_(INVALID_SERVICE|INVALID_CORRELATION|CONFLICTING_SERVICE|ELIGIBLE)")&&counts[1]>0);
                for(int i=0;i<counts.length;i++)if(i!=1)require(counts[i]==0);
                if("START_ELIGIBLE".equals(label))eligible=counts[1];
            }
            String[] durationFields={"averageMs","p95Ms","p50Ms","p99Ms"};
            Double[] durations=new Double[4];
            for(int i=0;i<durationFields.length;i++){
                JsonNode value=f.path(10+i).path("v");Double ms=null;
                if(!value.isNull()&&!value.isMissingNode()){ms=Double.parseDouble(value.asText());require(Double.isFinite(ms)&&ms>0&&ms<=followupMinutes*60000L);}
                require((ms!=null)==(counts[7]>0));
                durations[i]=ms;
                item.put(durationFields[i],ms);
            }
            if(counts[7]>0)require(durations[2]<=durations[1]&&durations[1]<=durations[3]);
            result.add(item);
        }
        require(eligible==startEvents);
        return result;
    }
    private static void require(boolean ok){if(!ok)throw new BigQueryCollectionException(BigQueryCollectionException.Category.INVALID_RESULT);}
}
