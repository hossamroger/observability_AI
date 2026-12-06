package ae.sharjah.digital.observability.service;

import ae.sharjah.digital.observability.domain.ServiceCatalogAlias;
import ae.sharjah.digital.observability.persistence.ServiceCatalogRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ServiceCatalogService {
    private static final Logger LOG=LoggerFactory.getLogger(ServiceCatalogService.class);
    private final ServiceCatalogRepository repository;
    private final ObjectMapper json;

    public ServiceCatalogService(ServiceCatalogRepository repository,ObjectMapper json){
        this.repository=repository;this.json=json;
    }
    public Snapshot read(){
        ServiceCatalogRepository.StoredCatalog stored=repository.read();
        try{
            List<ServiceCatalogAlias> aliases=json.readValue(stored.json,new TypeReference<List<ServiceCatalogAlias>>(){});
            if(aliases==null||stored.revision<0||stored.revision>9007199254740990L
                    ||(stored.revision==0&&!aliases.isEmpty())||(stored.revision>0&&aliases.isEmpty()))
                throw new IllegalArgumentException("Invalid stored catalog");
            if(!aliases.isEmpty())ServiceCatalogValidator.validate(aliases);
            return new Snapshot(stored.revision,stored.updatedAtUtc,aliases);
        }catch(JsonProcessingException|IllegalArgumentException invalid){
            LOG.error("event=service_catalog_invalid_storage");
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Stored catalog is invalid");
        }
    }

    @Transactional
    public Snapshot replace(long expectedRevision,List<ServiceCatalogAlias> aliases){
        if(expectedRevision<0||expectedRevision>=9007199254740990L)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid catalog revision");
        final String document;
        try{
            ServiceCatalogValidator.validate(aliases);
            document=json.writeValueAsString(aliases);
            if(document.length()>2000000)throw new IllegalArgumentException("Catalog too large");
        }catch(JsonProcessingException|IllegalArgumentException invalid){
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid catalog mappings");
        }
        String updated=Instant.now().toString();
        if(!repository.replace(expectedRevision,document,updated))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Catalog changed; reload before importing");
        LOG.info("event=service_catalog_replaced revision={} alias_count={}",expectedRevision+1,aliases.size());
        return new Snapshot(expectedRevision+1,updated,aliases);
    }

    public static final class Snapshot {
        public final long revision;
        public final String updatedAtUtc;
        public final List<ServiceCatalogAlias> aliases;
        Snapshot(long revision,String updatedAtUtc,List<ServiceCatalogAlias> aliases){
            this.revision=revision;this.updatedAtUtc=updatedAtUtc;
            this.aliases=Collections.unmodifiableList(new ArrayList<>(aliases));
        }
    }
}
