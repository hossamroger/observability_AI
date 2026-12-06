package ae.sharjah.digital.observability.connector;

import java.net.URI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

/** One shared extra read per query execution. Never replays a query submission. */
final class BigQueryReadRetry {
    private static final Logger LOG=LoggerFactory.getLogger(BigQueryReadRetry.class);
    private final RestTemplate http;
    private boolean used;

    BigQueryReadRetry(RestTemplate http) { this.http=http; }
    boolean wasUsed(){return used;}

    String get(URI uri,HttpHeaders headers,String phase) {
        try {
            return read(uri,headers);
        } catch(ResourceAccessException failure) {
            String category=BigQueryFailureDiagnostics.category(failure);
            if(used||Thread.currentThread().isInterrupted()
                    ||!("NETWORK_CONNECTION".equals(category)||"NETWORK_TIMEOUT".equals(category)))throw failure;
            used=true;
            LOG.warn("event=bigquery_read_retry phase={} category={} retry=1",phase,category);
            try {Thread.sleep(250L);}catch(InterruptedException interrupted){
                Thread.currentThread().interrupt();
                throw failure;
            }
            return read(uri,headers);
        }
    }

    private String read(URI uri,HttpHeaders headers) {
        return http.exchange(uri,HttpMethod.GET,new HttpEntity<Void>(headers),String.class).getBody();
    }
}
