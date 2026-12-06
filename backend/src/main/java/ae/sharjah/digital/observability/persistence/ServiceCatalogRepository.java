package ae.sharjah.digital.observability.persistence;

import java.io.StringReader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ServiceCatalogRepository {
    private final JdbcTemplate jdbc;
    public ServiceCatalogRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}

    public StoredCatalog read(){
        return jdbc.queryForObject("SELECT REVISION_NO,CATALOG_JSON,UPDATED_AT_UTC FROM OBS_SERVICE_CATALOG WHERE CATALOG_ID=1",
                (rs,n)->new StoredCatalog(rs.getLong(1),rs.getString(2),rs.getString(3)));
    }

    /** Single-statement compare-and-set, safe across backend instances. */
    public boolean replace(long expectedRevision,String json,String updatedAtUtc){
        int count=jdbc.update("UPDATE OBS_SERVICE_CATALOG SET REVISION_NO=REVISION_NO+1,CATALOG_JSON=?,UPDATED_AT_UTC=? "
                +"WHERE CATALOG_ID=1 AND REVISION_NO=?", statement->{
            statement.setClob(1,new StringReader(json));
            statement.setString(2,updatedAtUtc);
            statement.setLong(3,expectedRevision);
        });
        return count==1;
    }

    public static final class StoredCatalog {
        public final long revision;
        public final String json,updatedAtUtc;
        StoredCatalog(long revision,String json,String updatedAtUtc){
            this.revision=revision;this.json=json;this.updatedAtUtc=updatedAtUtc;
        }
    }
}
