import { HttpErrorResponse } from '@angular/common/http';

const explanations: Record<string,string> = {
  BIGQUERY_BYTE_LIMIT: 'Query exceeded the configured BigQuery byte limit. A shorter period may help when it selects fewer export tables. Review query cost before changing the cap.',
  BIGQUERY_INVALID_QUERY: 'BigQuery rejected the SQL. Check the report ID in backend logs.',
  BIGQUERY_QUERY_PENDING: 'The BigQuery job did not finish within the polling limit. It may still be running; do not immediately repeat it.',
  BIGQUERY_JOB_TIMEOUT_OR_STOPPED: 'BigQuery reported a stopped or timed-out job.',
  BIGQUERY_PAGINATED_RESULT: 'The result exceeds the supported report size. Select a narrower period.',
  BIGQUERY_EXPORT_TABLE_UNAVAILABLE: 'A required GA4 export table is unavailable.',
  BIGQUERY_ACCESS_DENIED: 'BigQuery denied access. Check service account permissions.',
  BIGQUERY_QUOTA_LIMIT: 'BigQuery reported a quota or rate limit.',
  BIGQUERY_RESOURCE_LIMIT: 'BigQuery reported a resource limit.',
  BIGQUERY_PROVIDER_UNAVAILABLE: 'BigQuery reported a temporary provider error.',
  BIGQUERY_INVALID_RESULT: 'The report failed result validation.',
  BIGQUERY_INVALID_CONFIG: 'BigQuery configuration is invalid.',
  NETWORK_TIMEOUT: 'Connection to BigQuery timed out.',
  NETWORK_CONNECTION: 'Could not connect to BigQuery.',
  TLS_FAILURE: 'TLS connection to BigQuery failed.',
  INVALID_RESPONSE: 'The report received an invalid response.',
  HTTP_403: 'BigQuery returned HTTP 403. Check access or quota limits.',
  HTTP_429: 'BigQuery returned HTTP 429. Check provider quota.',
  HTTP_401: 'BigQuery authentication failed.',
  HTTP_400: 'BigQuery returned HTTP 400. Check report diagnostics.'
};
export function analyticsErrorMessage(error: HttpErrorResponse): string {
  const code=typeof error.error?.code==='string'?error.error.code:'';
  if(error.status===429){
    if(code==='REPORT_RUNNING')return 'Another analytics report is running. Retry after it finishes.';
    const seconds=error.error?.retryAfterSeconds;
    if(code==='REPORT_COOLDOWN'&&typeof seconds==='number'&&Number.isFinite(seconds)&&seconds>0)
      return 'Reporting cooldown: retry in '+Math.ceil(seconds)+' seconds (at the time of this response), or after the pending request completes.';
    return 'Another report is running or the shared cooldown has not elapsed.';
  }
  if(error.status===400)return 'Invalid report definition or reporting window.';
  if(error.status===503)return 'On-demand analytics is unavailable or disabled.';
  const id=typeof error.error?.reportId==='string'&&/^[0-9a-f-]{36}$/.test(error.error.reportId)?' Report ID: '+error.error.reportId:'';
  const safe=/^(BIGQUERY_[A-Z_]+|HTTP_[0-9]{3}|NETWORK_[A-Z_]+|TLS_FAILURE|INVALID_RESPONSE|INTERNAL_ERROR|UNKNOWN_ERROR)$/.test(code)?code:'';
  return ((safe&&Object.prototype.hasOwnProperty.call(explanations,safe)?explanations[safe]:'Analytics request failed. Check backend report diagnostics.')+(safe?' ['+safe+']':'')+id);
}
