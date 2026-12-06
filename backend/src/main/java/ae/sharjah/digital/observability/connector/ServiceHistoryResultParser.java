package ae.sharjah.digital.observability.connector;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class ServiceHistoryResultParser {
    private ServiceHistoryResultParser(){}
    static List<Map<String,Object>> parse(JsonNode rows,Instant start,Instant end,int bucketSeconds){
        long lengthMicros=Duration.between(start,end).toNanos()/1000;
        long bucketMicros=bucketSeconds*1000000L;
        require(lengthMicros>0&&bucketMicros>0);
        long expected=(lengthMicros-1)/bucketMicros+1;
        require(expected<=168&&rows.isArray()&&rows.size()==expected);
        List<Map<String,Object>> points=new ArrayList<>();
        for(int i=0;i<rows.size();i++){
            JsonNode f=rows.get(i).path("f");require(f.size()==6);
            long[] values=new long[6];
            for(int j=0;j<values.length;j++){
                values[j]=Long.parseLong(f.path(j).path("v").asText());require(values[j]>=0);
            }
            require(values[0]==i&&values[1]>=values[2]&&values[2]>=values[3]&&values[3]>=values[4]&&values[3]>=values[5]);
            Instant bucketStart=start.plusSeconds(i*(long)bucketSeconds);
            Instant bucketEnd=bucketStart.plusSeconds(bucketSeconds);
            if(bucketEnd.isAfter(end))bucketEnd=end;
            Map<String,Object> point=new LinkedHashMap<>();
            point.put("startUtc",bucketStart.toString());point.put("endUtc",bucketEnd.toString());
            point.put("totalEvents",values[1]);point.put("matchedEvents",values[2]);point.put("events",values[3]);
            point.put("sessions",values[4]);point.put("users",values[5]);
            points.add(point);
        }
        return points;
    }
    private static void require(boolean valid){if(!valid)throw new BigQueryCollectionException(BigQueryCollectionException.Category.INVALID_RESULT);}
}
