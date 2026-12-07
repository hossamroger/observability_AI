import { ExplorerRow, Platform } from '../metric.model';

export const CORRELATION_KEYS=['application_id','application_number','transaction_id','request_id','payment_attempt_id','payment_id'];
export const RESULT_KEYS=['action_result','application_status','transaction_status','payment_status','payment_result','status','result'];
export const FILTER_KEYS=['action_type','application_step','event_type','step_name','payment_method','payment_type'];
export const isServiceKey=(key:string)=>/^(service|workflow|process|bpmn|application)[A-Za-z0-9_]{0,55}$/i.test(key)
  &&!CORRELATION_KEYS.includes(key)&&!RESULT_KEYS.includes(key)&&!FILTER_KEYS.includes(key)
  &&!/^service_?name$/i.test(key);
const eventLabel=/^v_[A-Za-z_][A-Za-z0-9_]{0,63}$/;

export interface ParameterPresence {key:string;events:number;}
export interface EventKeys {name:string;events:number;parameters:ParameterPresence[];}
export interface LifecyclePair {start:string;outcome:string;serviceKeys:string[];correlationKeys:string[];resultKeys:string[];}
export function discoverEvents(rows:ExplorerRow[],platform:Platform):EventKeys[]{
  const events=new Map<string,EventKeys>();
  for(const row of rows){
    if(row.platform===platform&&row.kind==='EVENT'&&eventLabel.test(row.label)){
      const name=row.label.slice(2);
      events.set(name,{name,events:row.events,parameters:[]});
    }
  }
  for(const row of rows){
    if(row.platform!==platform||row.kind!=='PARAMETER'||!eventLabel.test(row.detail))continue;
    const event=events.get(row.label.slice(2));
    if(event&&row.label==='v_'+event.name&&row.events>0)event.parameters.push({key:row.detail.slice(2),events:row.events});
  }
  return [...events.values()].sort((a,b)=>a.name.localeCompare(b.name));
}
export function evaluatePair(start:EventKeys|undefined,outcome:EventKeys|undefined):LifecyclePair{
  const end=new Set(outcome?.parameters.map(p=>p.key)??[]);
  const common=[...new Set((start?.parameters??[]).map(p=>p.key).filter(k=>end.has(k)))].sort();
  return {start:start?.name??'',outcome:outcome?.name??'',serviceKeys:common.filter(isServiceKey),
    correlationKeys:CORRELATION_KEYS.filter(k=>common.includes(k)),resultKeys:RESULT_KEYS.filter(k=>end.has(k))};
}
export function compatible(pair:LifecyclePair):boolean{
  return !!pair.start&&!!pair.outcome&&pair.start!==pair.outcome&&pair.serviceKeys.length>0&&pair.correlationKeys.length>0&&pair.resultKeys.length>0;
}
export function discoverPairs(events:EventKeys[]):LifecyclePair[]{
  const hasServiceAndCorrelation=(e:EventKeys)=>e.parameters.some(p=>isServiceKey(p.key))&&e.parameters.some(p=>CORRELATION_KEYS.includes(p.key));
  const starts=events.filter(hasServiceAndCorrelation);
  const outcomes=starts.filter(e=>e.parameters.some(p=>RESULT_KEYS.includes(p.key)));
  const pairs:LifecyclePair[]=[];
  for(const start of starts)for(const outcome of outcomes){
    const pair=evaluatePair(start,outcome);
    if(compatible(pair))pairs.push(pair);
  }
  return pairs;
}
