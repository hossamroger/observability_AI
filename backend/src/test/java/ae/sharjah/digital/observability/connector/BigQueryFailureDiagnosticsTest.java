package ae.sharjah.digital.observability.connector;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

class BigQueryFailureDiagnosticsTest {
    @Test void unwrapsSafeCategoriesAndNetworkTimeouts(){
        assertEquals("BIGQUERY_PAGINATED_RESULT",BigQueryFailureDiagnostics.category(new IllegalStateException(new BigQueryCollectionException(BigQueryCollectionException.Category.PAGINATED_RESULT))));
        assertEquals("NETWORK_TIMEOUT",BigQueryFailureDiagnostics.category(new IllegalStateException(new java.net.SocketTimeoutException("private host"))));
    }
    @Test void recognizesByteLimitWithoutExposingVendorMessage(){
        String body="{\"error\":{\"errors\":[{\"reason\":\"billingTierLimitExceeded\",\"message\":\"Query exceeded limit for bytes billed: private table\"}]}}";
        HttpClientErrorException error=new HttpClientErrorException(HttpStatus.BAD_REQUEST,"Bad request",body.getBytes(StandardCharsets.UTF_8),StandardCharsets.UTF_8);
        assertEquals("BIGQUERY_BYTE_LIMIT",BigQueryFailureDiagnostics.category(new IllegalStateException(error)));
    }
    @Test void mapsProviderErrors() throws Exception {
        assertEquals(BigQueryCollectionException.Category.INVALID_QUERY,BigQueryFailureDiagnostics.classifyProviderError(new ObjectMapper().readTree("[{\"reason\":\"invalidQuery\"}]")));
        assertEquals(BigQueryCollectionException.Category.QUERY_ERRORS,BigQueryFailureDiagnostics.classifyProviderError(new ObjectMapper().readTree("[{\"reason\":\"unknownPrivateReason\"}]")));
    }
}
