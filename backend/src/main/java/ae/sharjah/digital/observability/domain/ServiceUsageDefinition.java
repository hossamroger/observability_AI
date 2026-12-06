package ae.sharjah.digital.observability.domain;

public final class ServiceUsageDefinition {
    public final String platform,event,key,historyIdentifier;
    public final int historyBucketSeconds;
    public ServiceUsageDefinition(String platform,String event,String key) {
        this(platform,event,key,null,0);
    }

    private ServiceUsageDefinition(String platform,String event,String key,String historyIdentifier,int historyBucketSeconds) {
        if(platform==null||!platform.matches("WEB|ANDROID|IOS")||event==null||!event.matches("[A-Za-z_][A-Za-z0-9_]{0,63}")
            ||key==null||!key.matches("(?i)(service|workflow|process|bpmn|application)[A-Za-z0-9_]{0,55}"))
            throw new IllegalArgumentException("Invalid service usage definition");
        this.platform=platform;this.event=event;this.key=key;
        if(historyIdentifier!=null&&(!(historyIdentifier.matches("[A-Z]{2,8}-[0-9]{2,6}")||
            (allowsNumericId()&&historyIdentifier.matches("[0-9]{1,12}")))
            ||!(historyBucketSeconds==300||historyBucketSeconds==900||historyBucketSeconds==3600)))
            throw new IllegalArgumentException("Invalid service history definition");
        this.historyIdentifier=historyIdentifier;this.historyBucketSeconds=historyBucketSeconds;
    }
    public boolean allowsNumericId(){return "service_id".equalsIgnoreCase(key)||"serviceid".equalsIgnoreCase(key);}
    public static ServiceUsageDefinition history(String platform,String event,String key,String identifier,int bucketSeconds){
        if(identifier==null)throw new IllegalArgumentException("Service identifier is required");
        return new ServiceUsageDefinition(platform,event,key,identifier,bucketSeconds);
    }
    public boolean isHistory(){return historyIdentifier!=null;}
    public String cacheKey(){return platform+"|"+event+"|"+key+(isHistory()?"|HISTORY|"+historyIdentifier+"|"+historyBucketSeconds:"");}
}
