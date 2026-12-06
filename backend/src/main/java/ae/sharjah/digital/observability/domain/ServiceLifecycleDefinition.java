package ae.sharjah.digital.observability.domain;

import java.util.Arrays;

/** Explicitly configured observed transaction cohort, not an authoritative business status. */
public final class ServiceLifecycleDefinition {
    public final String platform,startEvent,outcomeEvent,serviceKey,correlationKey,resultKey,successValue,failureValue,filterKey,filterValue;
    public final int followupMinutes;
    public ServiceLifecycleDefinition(String platform,String startEvent,String outcomeEvent,String serviceKey,
            String correlationKey,String resultKey,String successValue,String failureValue,String filterKey,String filterValue,int followupMinutes) {
        ServiceUsageDefinition start=new ServiceUsageDefinition(platform,startEvent,serviceKey);
        new ServiceUsageDefinition(platform,outcomeEvent,serviceKey);
        if(startEvent.equals(outcomeEvent)||!matches(correlationKey,"application_id|application_number|transaction_id|request_id")
                ||!matches(resultKey,"action_result|application_status|transaction_status|status|result")
                ||!token(successValue)||!token(failureValue)||successValue.equalsIgnoreCase(failureValue)
                ||!Arrays.asList(5,15,30,60).contains(followupMinutes)
                ||filterKey==null||filterValue==null
                ||(!filterKey.isEmpty()&&(!matches(filterKey,"action_type|application_step|event_type|step_name")||!token(filterValue)))
                ||(filterKey.isEmpty()&&!filterValue.isEmpty())||serviceKey.equals(correlationKey)||serviceKey.equals(resultKey))
            throw new IllegalArgumentException("Invalid lifecycle definition");
        this.platform=start.platform;this.startEvent=startEvent;this.outcomeEvent=outcomeEvent;this.serviceKey=serviceKey;
        this.correlationKey=correlationKey;this.resultKey=resultKey;this.successValue=successValue;this.failureValue=failureValue;
        this.filterKey=filterKey;this.filterValue=filterValue;this.followupMinutes=followupMinutes;
    }
    public boolean allowsNumericId(){return "service_id".equalsIgnoreCase(serviceKey)||"serviceid".equalsIgnoreCase(serviceKey);}
    private static boolean token(String value){return matches(value,"[A-Za-z0-9_ .-]{1,64}")&&value.equals(value.trim())&&!value.isEmpty();}
    private static boolean matches(String value,String regex){return value!=null&&value.matches(regex);}
    public String cacheKey(){return String.join("|",platform,startEvent,outcomeEvent,serviceKey,correlationKey,resultKey,
            successValue,failureValue,filterKey,filterValue,Integer.toString(followupMinutes));}
}
