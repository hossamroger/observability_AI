import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, catchError, defer, finalize, of, shareReplay, switchMap, tap, throwError, timeout, timer } from 'rxjs';
import { cooldownDelayMs, reportCacheKey } from './report-request-policy';
import { DashboardOverview, ApplicationRange, MetricObservation, ExplorerReport, JourneyRequest, JourneyReport, ScreenFlowReport, ServiceUsageRequest, ServiceUsageReport, ServiceLifecycleRequest, ServiceLifecycleReport, ServiceSessionRequest, ServiceSessionReport, ServiceUsageHistoryRequest, ServiceUsageHistoryReport } from './metric.model';

@Injectable({ providedIn: 'root' })
export class DashboardService {
  private readonly apiPath = '/api/v1';
  constructor(private readonly http: HttpClient) {}
  private readonly reportCache = new Map<string,{value:unknown;expires:number}>();
  private readonly reportsInFlight = new Map<string,Observable<unknown>>();
  private waitingKey?: string;
  reportWaitUntil?: number;

  /** A retry is only allowed when our backend explicitly rejected a request
   * before starting it. Provider errors and unknown 429 responses are not replayed.
   * Ref-counting cancels a pending timer when the requesting views are destroyed.
   */
  private requestReport<T>(key:string, request:()=>Observable<T>):Observable<T> {
    return defer(()=>{
      const cached=this.reportCache.get(key);
      if(cached&&cached.expires>Date.now())return of(cached.value as T);
      if(cached)this.reportCache.delete(key);
      const existing=this.reportsInFlight.get(key);
      if(existing)return existing as Observable<T>;
      const releaseWait=()=>{
        if(this.waitingKey===key){this.waitingKey=undefined;this.reportWaitUntil=undefined;}
      };
      const shared=defer(request).pipe(
        catchError(error=>{
          const delay=cooldownDelayMs(error);
          if(delay===null||this.waitingKey!==undefined)return throwError(()=>error);
          this.waitingKey=key;this.reportWaitUntil=Date.now()+delay;
          return timer(delay).pipe(switchMap(()=>{
            releaseWait();
            return defer(request);
          }));
        }),
        tap(value=>{
          this.reportCache.set(key,{value,expires:Date.now()+30000});
          while(this.reportCache.size>10){
            const oldest=this.reportCache.keys().next().value;
            if(oldest===undefined)break;
            this.reportCache.delete(oldest);
          }
        }),
        finalize(()=>{releaseWait();this.reportsInFlight.delete(key);}),
        shareReplay({bufferSize:1,refCount:true})
      );
      this.reportsInFlight.set(key,shared);
      return shared;
    });
  }

  loadOverview(): Observable<DashboardOverview> {
    return this.http.get<DashboardOverview>(`${this.apiPath}/overview`, {params: {includeServiceMetrics: false}}).pipe(timeout(20000));
  }

  loadServiceWindow(minutes: number): Observable<import('./metric.model').MetricObservation[]> {
    return this.http.get<import('./metric.model').MetricObservation[]>(`${this.apiPath}/service-window`, {params: {minutes}});
  }

  loadServiceHistory(serviceId: string, minutes: number): Observable<import('./metric.model').MetricObservation[]> {
    return this.http.get<import('./metric.model').MetricObservation[]>(`${this.apiPath}/service-history`, {params: {serviceId, minutes}});
  }

  loadApplicationRange(params: Record<string,string>): Observable<ApplicationRange> {
    return this.requestReport(reportCacheKey("application-range",params),()=>this.http.post<ApplicationRange>(`${this.apiPath}/application-range`, null, {params}));
  }

  loadJourney(request: JourneyRequest): Observable<JourneyReport> {
    return this.requestReport(reportCacheKey("application-journey",request),()=>this.http.post<JourneyReport>(`${this.apiPath}/application-journey`,request));
  }

  loadServiceSessionJourney(request: ServiceSessionRequest): Observable<ServiceSessionReport> {
    return this.requestReport(reportCacheKey("application-service-session-journey",request),()=>this.http.post<ServiceSessionReport>(`${this.apiPath}/application-service-session-journey`,request));
  }

  loadServiceLifecycle(request: ServiceLifecycleRequest): Observable<ServiceLifecycleReport> {
    return this.requestReport(reportCacheKey("application-service-lifecycle",request),()=>this.http.post<ServiceLifecycleReport>(`${this.apiPath}/application-service-lifecycle`,request));
  }

  loadServiceUsageHistory(request: ServiceUsageHistoryRequest): Observable<ServiceUsageHistoryReport> {
    return this.requestReport(reportCacheKey("application-service-usage-history",request),()=>this.http.post<ServiceUsageHistoryReport>(`${this.apiPath}/application-service-usage-history`,request));
  }

  loadServiceUsage(request: ServiceUsageRequest): Observable<ServiceUsageReport> {
    return this.requestReport(reportCacheKey("application-service-usage",request),()=>this.http.post<ServiceUsageReport>(`${this.apiPath}/application-service-usage`,request));
  }

  loadScreenFlow(params: Record<string,string>): Observable<ScreenFlowReport> {
    return this.requestReport(reportCacheKey("application-screen-flow",params),()=>this.http.post<ScreenFlowReport>(`${this.apiPath}/application-screen-flow`,null,{params}));
  }

  loadApplicationExplorer(params: Record<string,string>): Observable<ExplorerReport> {
    return this.requestReport(reportCacheKey("application-explorer",params),()=>this.http.post<ExplorerReport>(`${this.apiPath}/application-explorer`,null,{params}));
  }

  loadApplicationSourceHistory(minutes: number): Observable<ApplicationRange> {
    return this.requestReport(reportCacheKey("application-source-history",{minutes}),()=>this.http.post<ApplicationRange>(`${this.apiPath}/application-source-history`, null, {params: {minutes}}));
  }

  loadApplicationHistory(platform: string, metric: string, minutes: number): Observable<MetricObservation[]> {
    return this.http.get<MetricObservation[]>(`${this.apiPath}/application-history`, {params: {platform,metric,minutes}});
  }

  observeChanges(onChange: () => void): EventSource {
    const stream = new EventSource(`${this.apiPath}/stream`);
    stream.addEventListener('metrics-updated', onChange);
    return stream;
  }
}
