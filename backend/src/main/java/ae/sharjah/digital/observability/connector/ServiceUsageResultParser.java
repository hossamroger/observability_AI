package ae.sharjah.digital.observability.connector;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;

final class ServiceUsageResultParser {
    private ServiceUsageResultParser(){}
    static List<Map<String,Object>> parse(JsonNode rows,boolean allowNumericId){
        require(rows.isArray());
        if(rows.size()>5000)throw new BigQueryCollectionException(BigQueryCollectionException.Category.PAGINATED_RESULT);
        List<Map<String,Object>> result=new ArrayList<>();
        Set<String> keys=new HashSet<>();
        long total=-1,quality=0,matched=0,services=0;
        for(JsonNode row:rows){
            JsonNode f=row.path("f");require(f.size()==5);
            String kind=f.path(0).path("v").asText(),label=f.path(1).path("v").asText();
            long events=Long.parseLong(f.path(2).path("v").asText()),sessions=Long.parseLong(f.path(3).path("v").asText()),users=Long.parseLong(f.path(4).path("v").asText());
            require(events>=0&&sessions>=0&&users>=0&&sessions<=events&&users<=events&&keys.add(kind+"|"+label));
            if("TOTAL".equals(kind)){require("ALL".equals(label)&&total<0);total=events;}
            else if("QUALITY".equals(kind)){require(label.matches("MATCHED|MISSING|AMBIGUOUS|UNSUPPORTED")&&events>0);quality+=events;if("MATCHED".equals(label))matched=events;}
            else if("SERVICE".equals(kind)){require((label.matches("[A-Z]{2,8}-[0-9]{2,6}")||(allowNumericId&&label.matches("[0-9]{1,12}")))&&events>0);services+=events;}
            else require(false);
            Map<String,Object> item=new LinkedHashMap<>();
            item.put("kind",kind);item.put("label",label);item.put("events",events);item.put("sessions",sessions);item.put("users",users);result.add(item);
        }
        require(total>=0&&total==quality&&matched==services);
        return result;
    }
    private static void require(boolean ok){if(!ok)throw new BigQueryCollectionException(BigQueryCollectionException.Category.INVALID_RESULT);}
}
