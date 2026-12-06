package ae.sharjah.digital.observability.service;

import ae.sharjah.digital.observability.domain.ServiceCatalogAlias;
import java.util.*;

final class ServiceCatalogValidator {
    private ServiceCatalogValidator(){}
    static void validate(List<ServiceCatalogAlias> aliases){
        if(aliases==null||aliases.isEmpty()||aliases.size()>5000)
            throw new IllegalArgumentException("Catalog must contain 1 to 5000 mappings");
        Set<String> keys=new HashSet<>();
        Map<String,String> names=new HashMap<>();
        for(ServiceCatalogAlias a:aliases){
            if(a==null||!matches(a.platform,"WEB|ANDROID|IOS")
                    ||!matches(a.event,"[A-Za-z_][A-Za-z0-9_]{0,63}")
                    ||!matches(a.parameter,"(?i)(service|workflow|process|bpmn|application)[A-Za-z0-9_]{0,55}")
                    ||!(matches(a.identifier,"[A-Z]{2,8}-[0-9]{2,6}")
                        ||(matches(a.parameter,"(?i)service_?id")&&matches(a.identifier,"[0-9]{1,12}")))
                    ||!matches(a.serviceCode,"[A-Z]{2,8}-[0-9]{2,6}")
                    ||a.serviceName==null||a.serviceName.trim().isEmpty()||a.serviceName.length()>250
                    ||a.serviceName.codePoints().anyMatch(ch->ch<32||ch==127))
                throw new IllegalArgumentException("Invalid catalog mapping");
            if(!keys.add(a.platform+"|"+a.event+"|"+a.parameter+"|"+a.identifier))
                throw new IllegalArgumentException("Duplicate catalog alias");
            String previous=names.putIfAbsent(a.serviceCode,a.serviceName);
            if(previous!=null&&!previous.equals(a.serviceName))
                throw new IllegalArgumentException("Conflicting service names");
        }
    }
    private static boolean matches(String value,String pattern){return value!=null&&value.matches(pattern);}
}
