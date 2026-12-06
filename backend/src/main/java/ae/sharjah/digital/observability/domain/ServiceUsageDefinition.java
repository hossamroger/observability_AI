package ae.sharjah.digital.observability.domain;

public final class ServiceUsageDefinition {
    public final String platform,event,key;
    public ServiceUsageDefinition(String platform,String event,String key) {
        if(platform==null||!platform.matches("WEB|ANDROID|IOS")||event==null||!event.matches("[A-Za-z_][A-Za-z0-9_]{0,63}")
            ||key==null||!key.matches("(?i)(service|workflow|process|bpmn|application)[A-Za-z0-9_]{0,55}"))
            throw new IllegalArgumentException("Invalid service usage definition");
        this.platform=platform;this.event=event;this.key=key;
    }
    public boolean allowsNumericId(){return "service_id".equalsIgnoreCase(key)||"serviceid".equalsIgnoreCase(key);}
    public String cacheKey(){return platform+"|"+event+"|"+key;}
}
