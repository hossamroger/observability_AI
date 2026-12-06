package ae.sharjah.digital.observability.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/** Explicit platform/event/parameter identifier mapping, never a customer identifier. */
public final class ServiceCatalogAlias {
    public final String platform,event,parameter,identifier,serviceCode,serviceName;

    @JsonCreator
    public ServiceCatalogAlias(@JsonProperty("platform") String platform,
            @JsonProperty("event") String event,@JsonProperty("parameter") String parameter,
            @JsonProperty("identifier") String identifier,@JsonProperty("serviceCode") String serviceCode,
            @JsonProperty("serviceName") String serviceName) {
        this.platform=platform;this.event=event;this.parameter=parameter;
        this.identifier=identifier;this.serviceCode=serviceCode;this.serviceName=serviceName;
    }
}
