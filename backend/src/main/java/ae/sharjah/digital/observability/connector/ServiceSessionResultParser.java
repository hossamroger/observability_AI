package ae.sharjah.digital.observability.connector;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;

final class ServiceSessionResultParser {
    private ServiceSessionResultParser(){}
    static List<Map<String,Object>> parse(JsonNode rows,boolean numeric,int followup){
        require(rows.isArray());
        if(rows.size()>5000)throw new BigQueryCollectionException(BigQueryCollectionException.Category.PAGINATED_RESULT);
        List<Map<String,Object>> result=new ArrayList<>();Set<String> keys=new HashSet<>();
        long sessions=0,events=0,eligibleSessions=0,eligibleEvents=0;
        for(JsonNode row:rows){
            JsonNode f=row.path("f");require(f.size()==9);
            String kind=f.path(0).path("v").asText(),label=f.path(1).path("v").asText();
            require(keys.add(kind+"|"+label));
            Map<String,Object> item=new LinkedHashMap<>();item.put("kind",kind);item.put("label",label);
            String[] fields={"sessions","events","reached","notReached","observing"};long[] n=new long[5];
            for(int i=0;i<n.length;i++){n[i]=Long.parseLong(f.path(i+2).path("v").asText());require(n[i]>=0);item.put(fields[i],n[i]);}
            if("SERVICE".equals(kind)){
                require((label.matches("[A-Z]{2,8}-[0-9]{2,6}")||(numeric&&label.matches("[0-9]{1,12}")))&&n[0]>0&&n[1]>=n[0]&&n[0]==n[2]+n[3]+n[4]);
                sessions+=n[0];events+=n[1];
            }else{
                require("QUALITY".equals(kind)&&label.matches("ELIGIBLE|INVALID_SERVICE|MULTIPLE_SERVICES|MISSING_SESSION|TARGET_MISSING_SESSION")
                    &&n[1]>=n[0]&&n[2]==0&&n[3]==0&&n[4]==0);
                if(label.endsWith("MISSING_SESSION"))require(n[0]==0);
                if("ELIGIBLE".equals(label)){eligibleSessions=n[0];eligibleEvents=n[1];}
            }
            for(int i=0;i<2;i++){
                JsonNode value=f.path(7+i).path("v");Double ms=null;
                if(!value.isNull()&&!value.isMissingNode()){ms=Double.parseDouble(value.asText());require(Double.isFinite(ms)&&ms>0&&ms<followup*60000L);}
                require((ms!=null)==(n[2]>0));item.put(i==0?"averageMs":"p95Ms",ms);
            }
            result.add(item);
        }
        require(sessions==eligibleSessions&&events==eligibleEvents);
        return result;
    }
    private static void require(boolean ok){if(!ok)throw new BigQueryCollectionException(BigQueryCollectionException.Category.INVALID_RESULT);}
}
