package ae.sharjah.digital.observability.connector;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.URI;
import javax.net.ssl.SSLException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class BigQueryReadRetryTest {
    private static final URI META=URI.create("https://example.test/table");
    private static final URI JOB=URI.create("https://example.test/job");
    private final RestTemplate http=new RestTemplate();
    private final MockRestServiceServer server=MockRestServiceServer.bindTo(http).build();
    private final HttpHeaders headers=new HttpHeaders();

    @Test void recoversTransientReadButSharesOneRetryAcrossPhases(){
        server.expect(requestTo(META)).andRespond(request->{throw new ConnectException("private endpoint");});
        server.expect(requestTo(META)).andRespond(withSuccess("metadata",org.springframework.http.MediaType.TEXT_PLAIN));
        server.expect(requestTo(JOB)).andRespond(request->{throw new SocketTimeoutException();});
        BigQueryReadRetry reads=new BigQueryReadRetry(http);
        assertEquals("metadata",reads.get(META,headers,"EXPORT_TABLE_LOOKUP"));
        assertTrue(reads.wasUsed());
        assertThrows(ResourceAccessException.class,()->reads.get(JOB,headers,"QUERY_RESULT_POLL"));
        server.verify();
    }

    @Test void pollingCanRecoverWithoutSubmittingAnotherQuery(){
        server.expect(requestTo(JOB)).andRespond(request->{throw new SocketTimeoutException();});
        server.expect(requestTo(JOB)).andRespond(withSuccess("complete",org.springframework.http.MediaType.TEXT_PLAIN));
        BigQueryReadRetry reads=new BigQueryReadRetry(http);
        assertEquals("complete",reads.get(JOB,headers,"QUERY_RESULT_POLL"));
        assertTrue(reads.wasUsed());
        server.verify();
    }

    @Test void authorizationAndMissingTableAreNotRetried(){
        server.expect(requestTo(META)).andRespond(withStatus(HttpStatus.FORBIDDEN));
        server.expect(requestTo(META)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        BigQueryReadRetry reads=new BigQueryReadRetry(http);
        assertThrows(HttpClientErrorException.Forbidden.class,()->reads.get(META,headers,"EXPORT_TABLE_LOOKUP"));
        assertThrows(HttpClientErrorException.NotFound.class,()->reads.get(META,headers,"EXPORT_TABLE_LOOKUP"));
        assertFalse(reads.wasUsed());
        server.verify();
    }

    @Test void tlsFailuresAreNotRetried(){
        server.expect(requestTo(META)).andRespond(request->{throw new SSLException("certificate");});
        BigQueryReadRetry reads=new BigQueryReadRetry(http);
        assertThrows(ResourceAccessException.class,()->reads.get(META,headers,"EXPORT_TABLE_LOOKUP"));
        assertFalse(reads.wasUsed());
        server.verify();
    }
}
