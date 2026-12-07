export type Platform = 'WEB' | 'ANDROID' | 'IOS' | 'BACKEND' | 'UNKNOWN';

export interface MetricObservation {
  id: string;
  sourceSystem: string;
  platform: Platform;
  serviceName: string;
  metricName: string;
  metricValue: number;
  metricUnit: string;
  collectedAtUtc: string;
  windowStartUtc: string;
  windowEndUtc: string;
  demo: boolean;
}

export interface SourceOutcome {
  sourceSystem: string;
  status: 'SUCCESS' | 'FAILED' | 'EMPTY' | 'PARTIAL';
  errorCategory: string | null;
  recordCount: number;
  executedAtUtc: string;
}

export interface CollectionSchedule {
  sourceSystem: string;
  state: 'AWAITING'|'SCHEDULED'|'COLLECTING'|'RETRY_SCHEDULED'|'DEGRADED'|'CIRCUIT_OPEN'|'RECOVERY_PROBE'|'RATE_LIMIT_BACKOFF';
  intervalMs: number;
  consecutiveFailures: number;
  lastSuccessfulAtUtc: string|null;
  nextAttemptAtUtc: string|null;
}
export interface Ga4QuotaSnapshot {
  collectedAtUtc: string;
  buckets: Record<string,{consumed:number;remaining:number}>;
}
export interface DashboardOverview {
  dataMode: 'DEMO' | 'LIVE';
  generatedAtUtc: string;
  metrics: MetricObservation[];
  sourceOutcomes?: SourceOutcome[];
  collectionSchedules?: CollectionSchedule[];
  ga4Quota?: Ga4QuotaSnapshot;
}

export interface ApplicationRange {
  windowStartUtc: string;
  windowEndUtc: string;
  generatedAtUtc: string;
  partial: boolean;
  bucketSeconds?: number;
  metrics: MetricObservation[];
}

export interface ExplorerRow {
  platform: Platform;
  kind: 'EVENT' | 'SCREEN' | 'PARAMETER';
  label: string;
  detail: string;
  version: string;
  events: number;
  sessions: number;
  users: number;
}
export interface ExplorerReport {
  windowStartUtc: string;
  windowEndUtc: string;
  generatedAtUtc: string;
  rows: ExplorerRow[];
}

export interface JourneyRequest {
  platform: Platform;
  correlation: 'SESSION'|'TRANSACTION';
  followupMinutes: number;
  stages: string[];
  from: string;
  to: string;
}
export interface JourneyStageResult {
  stage: string;
  reached: number;
  observedEvents: number;
  keyedEvents: number;
  averageMs: number|null;
  p50Ms: number|null;
  p95Ms: number|null;
  p99Ms: number|null;
  elapsedAverageMs: number|null;
  elapsedP50Ms: number|null;
  elapsedP95Ms: number|null;
  elapsedP99Ms: number|null;
}
export interface JourneyReport {
  platform: Platform;
  correlation: JourneyRequest['correlation'];
  followupMinutes: number;
  windowStartUtc: string;
  windowEndUtc: string;
  generatedAtUtc: string;
  rows: JourneyStageResult[];
}

export interface ScreenFlowRow {
  platform: 'ANDROID'|'IOS';
  kind: 'SCREEN'|'TRANSITION'|'ENGAGEMENT'|'QUALITY'|'MISSING_KEY';
  label: string;
  detail: string;
  nextLabel: string;
  nextDetail: string;
  version: string;
  observations: number;
  sessions: number;
  terminal: number;
  blocked: number;
  totalMs: number|null;
  averageMs: number|null;
  p50Ms: number|null;
  p95Ms: number|null;
  p99Ms: number|null;
}
export interface ScreenFlowReport {
  windowStartUtc: string;
  windowEndUtc: string;
  generatedAtUtc: string;
  rows: ScreenFlowRow[];
}

export interface ServiceUsageRequest {
  platform: Platform;
  event: string;
  key: string;
  from: string;
  to: string;
}
export interface ServiceUsageRow {
  kind: 'TOTAL'|'QUALITY'|'SERVICE';
  label: string;
  events: number;
  sessions: number;
  users: number;
}
export interface ServiceUsageReport {
  platform: Platform;
  event: string;
  key: string;
  windowStartUtc: string;
  windowEndUtc: string;
  generatedAtUtc: string;
  rows: ServiceUsageRow[];
}

export interface ServiceLifecycleRequest {
  from:string;to:string;platform:Platform;startEvent:string;outcomeEvent:string;serviceKey:string;
  correlationKey:string;resultKey:string;successValue:string;failureValue:string;
  filterKey:string;filterValue:string;followupMinutes:number;confirmed:boolean;
}
export interface ServiceLifecycleRow {
  kind:'SERVICE'|'QUALITY';label:string;transactions:number;events:number;successes:number;failures:number;
  noOutcome:number;unknownOutcome:number;observing:number;samples:number;averageMs:number|null;p95Ms:number|null;p50Ms:number|null;p99Ms:number|null;
}
export interface ServiceLifecycleReport {
  platform:Platform;startEvent:string;outcomeEvent:string;serviceKey:string;followupMinutes:number;
  windowStartUtc:string;windowEndUtc:string;generatedAtUtc:string;rows:ServiceLifecycleRow[];
}

export interface ServiceSessionRequest {
  from:string;to:string;platform:Platform;startEvent:string;outcomeEvent:string;serviceKey:string;followupMinutes:number;
}
export interface ServiceSessionRow {
  kind:'SERVICE'|'QUALITY';label:string;sessions:number;events:number;reached:number;notReached:number;observing:number;
  averageMs:number|null;p95Ms:number|null;
}
export interface ServiceSessionReport {
  platform:Platform;startEvent:string;outcomeEvent:string;serviceKey:string;followupMinutes:number;correlation:'SESSION';
  windowStartUtc:string;windowEndUtc:string;generatedAtUtc:string;rows:ServiceSessionRow[];
}

export interface ServiceUsageHistoryRequest extends ServiceUsageRequest {identifier:string;}
export interface ServiceUsageHistoryPoint {
  startUtc:string;endUtc:string;totalEvents:number;matchedEvents:number;events:number;sessions:number;users:number;
}
export interface ServiceUsageHistoryReport {
  platform:Platform;event:string;key:string;identifier:string;bucketSeconds:number;
  windowStartUtc:string;windowEndUtc:string;generatedAtUtc:string;rows:ServiceUsageHistoryPoint[];
}
