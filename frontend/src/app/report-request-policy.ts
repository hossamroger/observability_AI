/** Only the application gateway's explicit pre-submission cooldown can be retried. */
export function cooldownDelayMs(error:unknown):number|null {
  if(!error||typeof error!=='object')return null;
  const response=error as {status?:unknown;error?:{code?:unknown;retryAfterSeconds?:unknown}};
  const seconds=response.error?.retryAfterSeconds;
  if(response.status!==429||response.error?.code!=='REPORT_COOLDOWN'||typeof seconds!=='number'
      ||!Number.isFinite(seconds)||seconds<=0||seconds>120)return null;
  return Math.ceil(seconds*1000)+250;
}

/** Sort object keys; preserve stage array order. Only report definitions, not raw data. */
export function reportCacheKey(kind:string, params:object):string {
  const canonical=(value:unknown):unknown=>{
    if(Array.isArray(value))return value.map(canonical);
    if(value&&typeof value==='object'){
      const object=value as Record<string,unknown>;
      return Object.fromEntries(Object.keys(object).sort().map(key=>[key,canonical(object[key])]));
    }
    return value;
  };
  return kind+'|'+JSON.stringify(canonical(params));
}
