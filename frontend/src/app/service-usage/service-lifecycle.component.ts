import { CommonModule } from '@angular/common';
import { Component, Input, OnChanges, OnDestroy, SimpleChanges } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Subscription } from 'rxjs';
import { DashboardService } from '../dashboard.service';
import { analyticsErrorMessage } from '../analytics-error';
import { ExplorerReport, Platform, ServiceLifecycleReport, ServiceLifecycleRequest, ServiceLifecycleRow } from '../metric.model';
import { ServiceAlias } from './service-catalog';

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
  readonly correlationKeys=['application_id','application_number','transaction_id','request_id'];
  readonly resultKeys=['action_result','application_status','transaction_status','status','result'];
  readonly filterKeys=['action_type','application_step','event_type','step_name'];
  constructor(private readonly dashboard:DashboardService){}
  ngOnChanges(changes:SimpleChanges):void{
    if(changes['platform']||changes['discovery']){
      this.subscription?.unsubscribe();this.loading=false;this.error='';this.report=undefined;this.confirmed=false;
      this.startEvent='';this.outcomeEvent='';this.serviceKey='';this.correlationKey='';this.resultKey='';
      this.successValue='';this.failureValue='';this.filterKey='';this.filterValue='';this.search='';this.page=0;
    }
  }
  ngOnDestroy():void{this.subscription?.unsubscribe();}
  private keys(event:string):string[]{
    return (this.discovery?.rows??[]).filter(r=>r.platform===this.platform&&r.kind==='PARAMETER'&&r.label==='v_'+event&&r.detail.startsWith('v_')).map(r=>r.detail.slice(2));
  }
  get events():string[]{
    return [...new Set((this.discovery?.rows??[]).filter(r=>r.platform===this.platform&&r.kind==='EVENT'&&/^v_[A-Za-z_][A-Za-z0-9_]{0,63}$/.test(r.label)).map(r=>r.label.slice(2)))].sort();
  }
  get commonKeys():string[]{const end=new Set(this.keys(this.outcomeEvent));return [...new Set(this.keys(this.startEvent).filter(k=>end.has(k)))].sort();}
  get serviceOptions():string[]{return this.commonKeys.filter(k=>/^(service|workflow|process|bpmn|application)[A-Za-z0-9_]{0,55}$/i.test(k)&&!this.correlationKeys.includes(k)&&!this.resultKeys.includes(k));}
  get correlationOptions():string[]{return this.commonKeys.filter(k=>this.correlationKeys.includes(k));}
  get resultOptions():string[]{return this.resultKeys.filter(k=>this.keys(this.outcomeEvent).includes(k));}
  get filterOptions():string[]{return this.filterKeys.filter(k=>this.keys(this.outcomeEvent).includes(k));}
  resetDefinition():void{
    this.invalidate();
    this.serviceKey='';this.correlationKey='';this.resultKey='';this.filterKey='';this.filterValue='';
    this.successValue='';this.failureValue='';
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
