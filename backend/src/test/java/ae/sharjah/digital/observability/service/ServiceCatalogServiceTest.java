package ae.sharjah.digital.observability.service;

import ae.sharjah.digital.observability.domain.ServiceCatalogAlias;
import ae.sharjah.digital.observability.persistence.ServiceCatalogRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Arrays;
import java.util.Collections;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@SpringJUnitConfig(ServiceCatalogServiceTest.Config.class)
class ServiceCatalogServiceTest {
    @Configuration @EnableTransactionManagement
    static class Config {
        @Bean(destroyMethod="shutdown") EmbeddedDatabase dataSource(){
            return new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.H2)
                    .addScript("classpath:db/schema-h2.sql").build();
        }
        @Bean JdbcTemplate jdbc(DataSource ds){return new JdbcTemplate(ds);}
        @Bean DataSourceTransactionManager transactionManager(DataSource ds){return new DataSourceTransactionManager(ds);}
        @Bean ServiceCatalogRepository repository(JdbcTemplate jdbc){return new ServiceCatalogRepository(jdbc);}
        @Bean ServiceCatalogService service(ServiceCatalogRepository repository){return new ServiceCatalogService(repository,new ObjectMapper());}
    }

    @Autowired ServiceCatalogService service;
    @Autowired ServiceCatalogRepository repository;
    @Autowired JdbcTemplate jdbc;
    @BeforeEach void reset(){
        jdbc.update("UPDATE OBS_SERVICE_CATALOG SET REVISION_NO=0,CATALOG_JSON='[]',UPDATED_AT_UTC=NULL WHERE CATALOG_ID=1");
    }
    private ServiceCatalogAlias alias(String id,String name){
        return new ServiceCatalogAlias("IOS","example_click","service_id",id,"XX-001",name);
    }
    @Test void persistsAndReadsFromIndependentService(){
        assertEquals(0L,service.read().revision);
        assertTrue(service.read().aliases.isEmpty());
        ServiceCatalogService.Snapshot written=service.replace(0,Collections.singletonList(alias("032","Example service")));
        ServiceCatalogService.Snapshot read=new ServiceCatalogService(repository,new ObjectMapper()).read();
        assertEquals(1L,written.revision);
        assertEquals(1L,read.revision);
        assertEquals("032",read.aliases.get(0).identifier);
        assertEquals("Example service",read.aliases.get(0).serviceName);
        assertEquals(written.updatedAtUtc,read.updatedAtUtc);
    }
    @Test void rejectsStaleReplacementAndRetainsNewerCatalog(){
        service.replace(0,Collections.singletonList(alias("032","Example service")));
        ResponseStatusException failure=assertThrows(ResponseStatusException.class,
                ()->service.replace(0,Collections.singletonList(alias("33","New service"))));
        assertEquals(HttpStatus.CONFLICT,failure.getStatus());
        assertEquals("032",service.read().aliases.get(0).identifier);
        assertEquals(1L,service.read().revision);
    }
    @Test void rejectsDuplicateConflictingAndInvalidAliasesWithoutChangingStoredData(){
        service.replace(0,Collections.singletonList(alias("032","Example service")));
        for(java.util.List<ServiceCatalogAlias> rows:Arrays.asList(
                Arrays.asList(alias("32","Example service"),alias("32","Example service")),
                Arrays.asList(alias("32","Example service"),alias("33","Conflicting name")),
                Collections.singletonList(alias("example@example.test","Example service")),
                Collections.<ServiceCatalogAlias>emptyList())){
            assertEquals(HttpStatus.BAD_REQUEST,assertThrows(ResponseStatusException.class,()->service.replace(1,rows)).getStatus());
        }
        assertEquals(1L,service.read().revision);
        assertEquals("032",service.read().aliases.get(0).identifier);
    }
    @Test void successfulReplacementUpdatesTheWholeCatalog(){
        service.replace(0,Collections.singletonList(alias("032","Example service")));
        service.replace(1,Arrays.asList(alias("33","New name"),alias("34","New name")));
        assertEquals(2L,service.read().revision);
        assertEquals(2,service.read().aliases.size());
        assertEquals("33",service.read().aliases.get(0).identifier);
    }
}
