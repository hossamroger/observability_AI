package ae.sharjah.digital.observability.connector;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Locale;
import org.springframework.web.client.HttpStatusCodeException;

/** Only fixed classifications leave this class, never provider messages or request contents. */
public final class BigQueryFailureDiagnostics {
    private BigQueryFailureDiagnostics() { }

    public static BigQueryCollectionException.Category classifyProviderError(JsonNode errors) {
        for(JsonNode error:errors) {
            String reason=error.path("reason").asText();
            String message=error.path("message").asText().toLowerCase(Locale.ROOT);
            if(message.contains("maximum bytes billed")||message.contains("maximumbytesbilled")||message.contains("bytes billed limit")||message.contains("query exceeded limit for bytes billed"))
                return BigQueryCollectionException.Category.BYTE_LIMIT;
            switch(reason) {
                case "invalidQuery": return BigQueryCollectionException.Category.INVALID_QUERY;
                case "accessDenied": return BigQueryCollectionException.Category.ACCESS_DENIED;
                case "quotaExceeded": case "rateLimitExceeded": case "jobRateLimitExceeded": return BigQueryCollectionException.Category.QUOTA_LIMIT;
                case "resourcesExceeded": return BigQueryCollectionException.Category.RESOURCE_LIMIT;
                case "backendError": case "internalError": return BigQueryCollectionException.Category.PROVIDER_UNAVAILABLE;
                case "notFound": return BigQueryCollectionException.Category.EXPORT_TABLE_UNAVAILABLE;
                case "jobTimeout": case "timeout": case "stopped": return BigQueryCollectionException.Category.JOB_TIMEOUT_OR_STOPPED;
                default: break;
            }
        }
        return BigQueryCollectionException.Category.QUERY_ERRORS;
    }

    public static String category(Throwable failure) {
        String fallback="UNKNOWN_ERROR";
        for(int depth=0;failure!=null&&depth<20;depth++,failure=failure.getCause()) {
            if(failure instanceof BigQueryCollectionException)
                return ((BigQueryCollectionException)failure).category();
            if(failure instanceof HttpStatusCodeException) {
                HttpStatusCodeException http=(HttpStatusCodeException)failure;
                try {
                    String body=http.getResponseBodyAsString();
                    if(body.length()<=65536) {
                        JsonNode errors=new ObjectMapper().readTree(body).path("error").path("errors");
                        BigQueryCollectionException.Category category=classifyProviderError(errors);
                        if(category!=BigQueryCollectionException.Category.QUERY_ERRORS)return "BIGQUERY_"+category.name();
                    }
                }catch(Exception ignored){ /* Return status only. */ }
                return "HTTP_"+http.getRawStatusCode();
            }
            if(failure instanceof java.net.SocketTimeoutException)return "NETWORK_TIMEOUT";
            if(failure instanceof java.net.ConnectException||failure instanceof java.net.NoRouteToHostException||failure instanceof java.net.UnknownHostException)return "NETWORK_CONNECTION";
            if(failure instanceof javax.net.ssl.SSLException)return "TLS_FAILURE";
            if(failure instanceof NumberFormatException||failure instanceof com.fasterxml.jackson.core.JsonProcessingException)fallback="INVALID_RESPONSE";
            else if("UNKNOWN_ERROR".equals(fallback))fallback="INTERNAL_ERROR";
            if(failure.getCause()==failure)break;
        }
        return fallback;
    }
}
