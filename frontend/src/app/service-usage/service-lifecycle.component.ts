import { CommonModule } from '@angular/common';
import { Component, Input, OnChanges, OnDestroy, SimpleChanges } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Subscription } from 'rxjs';
import { DashboardService } from '../dashboard.service';
import { analyticsErrorMessage } from '../analytics-error';
import { ExplorerReport, Platform, ServiceLifecycleReport, ServiceLifecycleRequest, ServiceLifecycleRow } from '../metric.model';
import { ServiceAlias } from './service-catalog';
import { CORRELATION_KEYS, RESULT_KEYS, FILTER_KEYS, EventKeys, LifecyclePair, discoverEvents, discoverPairs, evaluatePair, compatible } from './lifecycle-discovery';

@Component({
  selector:'app-service-lifecycle',standalone:true,imports:[CommonModule,FormsModule],
  templateUrl:'./service-lifecycle.component.html',
  styleUrls:['../event-explorer/event-explorer.component.css','./service-usage.component.css']
})
export class ServiceLifecycleComponent implements OnChanges,OnDestroy {
  @Input() platform:Platform='WEB';
  @Input() discovery!:ExplorerReport;
  @Input() catalog:ServiceAlias[]=[];
  startEvent='';outcomeEvent='';serviceKey='';correlationKey='';resultKey='';
  successValue='';failureValue='';filterKey='';filterValue='';
  followupMinutes=15;confirmed=false;loading=false;error='';search='';page=0;
  report?:ServiceLifecycleReport;
  private subscription?:Subscription;
  private readonly pageSize=20;
  readonly correlationKeys=CORRELATION_KEYS;
  readonly resultKeys=RESULT_KEYS;
  readonly filterKeys=FILTER_KEYS;
  eventDefinitions:EventKeys[]=[];
  compatiblePairs:LifecyclePair[]=[];
  compatibleOnly=true;
  selectedPair='';
  private eventIndex=new Map<string,EventKeys>();
  constructor(private readonly dashboard:DashboardService){}
  ngOnChanges(changes:SimpleChanges):void{
    if(changes['platform']||changes['discovery']){
      this.eventDefinitions=discoverEvents(this.discovery?.rows??[],this.platform);
      this.eventIndex=new Map(this.eventDefinitions.map(e=>[e.name,e]));
      this.compatiblePairs=discoverPairs(this.eventDefinitions);
      this.selectedPair='';
      this.subscription?.unsubscribe();this.loading=false;this.error='';this.report=undefined;this.confirmed=false;
      this.startEvent='';this.outcomeEvent='';this.serviceKey='';this.correlationKey='';this.resultKey='';
      this.successValue='';this.failureValue='';this.filterKey='';this.filterValue='';this.search='';this.page=0;
    }
  }
  ngOnDestroy():void{this.subscription?.unsubscribe();}
  get startDefinition():EventKeys|undefined{return this.eventIndex.get(this.startEvent);}
  get outcomeDefinition():EventKeys|undefined{return this.eventIndex.get(this.outcomeEvent);}
  get pair():LifecyclePair{return evaluatePair(this.startDefinition,this.outcomeDefinition);}
  get events():string[]{return this.eventDefinitions.map(e=>e.name);}
  get startOptions():string[]{
    return this.compatibleOnly?[...new Set(this.compatiblePairs.map(p=>p.start))]:this.events;
  }
  get outcomeOptions():string[]{
    return this.compatibleOnly?[...new Set(this.compatiblePairs.filter(p=>p.start===this.startEvent).map(p=>p.outcome))]:this.events.filter(e=>e!==this.startEvent);
  }
  get suggestedPairs():LifecyclePair[]{return this.compatiblePairs.slice(0,50);}
  get serviceOptions():string[]{return this.pair.serviceKeys;}
  get correlationOptions():string[]{return this.pair.correlationKeys;}
  get resultOptions():string[]{return this.pair.resultKeys;}
  get filterOptions():string[]{return FILTER_KEYS.filter(k=>this.outcomeDefinition?.parameters.some(p=>p.key===k));}
  get pairCompatible():boolean{return compatible(this.pair);}
  choosePair(value:string):void{
    if(this.loading)return;
    const selected=this.compatiblePairs.find(p=>p.start+'|'+p.outcome===value);
    if(!selected)return;
    this.startEvent=selected.start;this.outcomeEvent=selected.outcome;
    this.resetDefinition();
    this.selectedPair=value;
  }
  chooseStart(value:string):void{
    this.startEvent=value;
    if(!this.outcomeOptions.includes(this.outcomeEvent))this.outcomeEvent='';
    this.resetDefinition();
  }
  chooseOutcome(value:string):void{this.outcomeEvent=value;this.resetDefinition();}
  changeCompatibility(value:boolean):void{
    this.compatibleOnly=value;
    if(!this.startOptions.includes(this.startEvent))this.startEvent='';
    if(!this.outcomeOptions.includes(this.outcomeEvent))this.outcomeEvent='';
    this.resetDefinition();
  }
  private resetDefinition():void{
    this.invalidate();this.selectedPair='';
    this.serviceKey=this.serviceOptions.length===1?this.serviceOptions[0]:'';
    this.correlationKey=this.correlationOptions.length===1?this.correlationOptions[0]:'';
    this.resultKey=this.resultOptions.length===1?this.resultOptions[0]:'';
    this.filterKey='';this.filterValue='';this.successValue='';this.failureValue='';
  }
  parameterNames(event:EventKeys|undefined,keys:string[]):string{
    return (event?.parameters??[]).filter(p=>keys.includes(p.key)).map(p=>p.key+' ('+p.events.toLocaleString()+')').join(', ')||'None observed';
  }
  serviceNames(event:EventKeys|undefined):string{
    const keys=(event?.parameters??[]).map(p=>p.key).filter(k=>/^(service|workflow|process|bpmn|application)/i.test(k)&&!CORRELATION_KEYS.includes(k)&&!RESULT_KEYS.includes(k));
    return this.parameterNames(event,keys);
  }
  invalidate():void{this.confirmed=false;this.report=undefined;this.error='';this.page=0;}
  changeFilter():void{this.filterValue='';this.invalidate();}
  private validValue(v:string):boolean{return /^[A-Za-z0-9_ .-]{1,64}$/.test(v)&&v===v.trim();}
  get enoughWindow():boolean{return !!this.discovery&&Date.parse(this.discovery.windowEndUtc)-Date.parse(this.discovery.windowStartUtc)>this.followupMinutes*60000;}
  get canRun():boolean{
    return !this.loading&&this.confirmed&&this.enoughWindow&&this.events.includes(this.startEvent)&&this.events.includes(this.outcomeEvent)
      &&this.startEvent!==this.outcomeEvent&&this.serviceOptions.includes(this.serviceKey)&&this.correlationOptions.includes(this.correlationKey)
      &&this.resultOptions.includes(this.resultKey)&&this.validValue(this.successValue)&&this.validValue(this.failureValue)
      &&this.successValue.toLowerCase()!==this.failureValue.toLowerCase()
      &&(this.filterKey?this.filterOptions.includes(this.filterKey)&&this.validValue(this.filterValue):!this.filterValue);
  }
  load():void{
    if(!this.canRun)return;
    const request:ServiceLifecycleRequest={from:this.discovery.windowStartUtc,to:this.discovery.windowEndUtc,platform:this.platform,
      startEvent:this.startEvent,outcomeEvent:this.outcomeEvent,serviceKey:this.serviceKey,correlationKey:this.correlationKey,
      resultKey:this.resultKey,successValue:this.successValue,failureValue:this.failureValue,filterKey:this.filterKey,
      filterValue:this.filterValue,followupMinutes:this.followupMinutes,confirmed:true};
    this.loading=true;this.error='';this.report=undefined;this.page=0;
    this.subscription=this.dashboard.loadServiceLifecycle(request).subscribe({
      next:r=>{this.loading=false;this.report=r;},
      error:err=>{this.loading=false;this.error=analyticsErrorMessage(err);}
    });
  }
  get services():ServiceLifecycleRow[]{return (this.report?.rows??[]).filter(r=>r.kind==='SERVICE');}
  get quality():ServiceLifecycleRow[]{return (this.report?.rows??[]).filter(r=>r.kind==='QUALITY');}
  total(key:'transactions'|'successes'|'failures'|'noOutcome'|'unknownOutcome'|'observing'|'events'):number{
    return this.services.reduce((sum,r)=>sum+r[key],0);
  }
  get excludedStarts():number{return this.quality.filter(r=>r.label.startsWith('START_')&&r.label!=='START_ELIGIBLE').reduce((s,r)=>s+r.events,0);}
  get repeatedStarts():number{return this.total('events')-this.total('transactions');}
  get mature():number{return this.total('transactions')-this.total('observing');}
  get successShare():number|null{return this.mature>0?100*this.total('successes')/this.mature:null;}
  get classifiedRate():number|null{
    const classified=this.total('successes')+this.total('failures');
    return classified?100*this.total('successes')/classified:null;
  }
  alias(row:ServiceLifecycleRow):ServiceAlias|undefined{
    const r=this.report;
    return r?this.catalog.find(a=>a.platform===r.platform&&a.event===r.startEvent&&a.parameter===r.serviceKey&&a.identifier===row.label):undefined;
  }
  get filteredRows():ServiceLifecycleRow[]{
    const q=this.search.trim().toLowerCase();
    return this.services.filter(r=>(r.label+' '+(this.alias(r)?.serviceCode??'')+' '+(this.alias(r)?.serviceName??'')).toLowerCase().includes(q))
      .sort((a,b)=>b.transactions-a.transactions||a.label.localeCompare(b.label));
  }
  get visibleRows():ServiceLifecycleRow[]{return this.filteredRows.slice(this.page*this.pageSize,(this.page+1)*this.pageSize);}
  get pageCount():number{return Math.max(1,Math.ceil(this.filteredRows.length/this.pageSize));}
  rowRate(row:ServiceLifecycleRow):number|null{return row.successes+row.failures?100*row.successes/(row.successes+row.failures):null;}
}
