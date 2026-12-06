package ae.sharjah.digital.observability.service;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Safe structured error for explicit analytics requests. */
public final class AnalyticsReportException extends ResponseStatusException {
    public final String code;
    public final String reportId;
    public final Long retryAfterSeconds;
    public AnalyticsReportException(HttpStatus status,String code,String reportId,Long retryAfterSeconds) {
        super(status,code);
        this.code=code;this.reportId=reportId;this.retryAfterSeconds=retryAfterSeconds;
    }
}
