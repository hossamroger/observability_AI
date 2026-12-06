package ae.sharjah.digital.observability.api;

import ae.sharjah.digital.observability.domain.ServiceCatalogAlias;
import ae.sharjah.digital.observability.service.ServiceCatalogService;
import java.util.*;
import javax.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/service-catalog")
public class ServiceCatalogController {
    private static final Logger LOG=LoggerFactory.getLogger(ServiceCatalogController.class);
    private final ServiceCatalogService catalog;
    private final boolean localWrite;
    private final boolean adminWrite;
    public ServiceCatalogController(ServiceCatalogService catalog,Environment environment,
            @Value("${monitoring.catalog.local-write-enabled:false}") boolean localWrite,
            @Value("${monitoring.catalog.admin-write-enabled:false}") boolean adminWrite){
        this.catalog=catalog;
        this.localWrite=localWrite&&environment.acceptsProfiles(Profiles.of("local & !weblogic"));
        this.adminWrite=adminWrite;
    }
    boolean canWrite(HttpServletRequest request){
        if(adminWrite&&request.getUserPrincipal()!=null&&request.isUserInRole("OBS_CATALOG_ADMIN"))return true;
        String remote=request.getRemoteAddr();
        return localWrite&&("127.0.0.1".equals(remote)||"::1".equals(remote)||"0:0:0:0:0:0:0:1".equals(remote));
    }

    @GetMapping
    public ResponseEntity<Map<String,Object>> read(HttpServletRequest request){
        return response(catalog.read(),canWrite(request));
    }
    @PutMapping(consumes=MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String,Object>> replace(@RequestBody Replacement request,HttpServletRequest http){
        if(!canWrite(http))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Catalog write is not authorized");
        if(request==null||request.expectedRevision==null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Catalog revision is required");
        return response(catalog.replace(request.expectedRevision,request.aliases),true);
    }
    private ResponseEntity<Map<String,Object>> response(ServiceCatalogService.Snapshot snapshot,boolean writable){
        Map<String,Object> body=new LinkedHashMap<>();
        body.put("revision",snapshot.revision);body.put("updatedAtUtc",snapshot.updatedAtUtc);
        body.put("aliases",snapshot.aliases);body.put("writable",writable);
        return ResponseEntity.ok().header("Cache-Control","no-store").body(body);
    }
    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String,String>> unavailable(DataAccessException failure){
        LOG.warn("event=service_catalog_database_unavailable category={}",failure.getClass().getSimpleName());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Collections.singletonMap("code","CATALOG_DATABASE_UNAVAILABLE"));
    }
    public static final class Replacement {
        public Long expectedRevision;
        public List<ServiceCatalogAlias> aliases;
    }
}
