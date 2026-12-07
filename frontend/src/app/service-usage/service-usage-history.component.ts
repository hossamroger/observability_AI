import { CommonModule } from '@angular/common';
import { Component,Input,OnChanges,OnDestroy,SimpleChanges } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Subscription } from 'rxjs';
import { DashboardService } from '../dashboard.service';
import { analyticsErrorMessage } from '../analytics-error';
import { ServiceUsageReport,ServiceUsageHistoryReport,ServiceUsageHistoryPoint } from '../metric.model';
import { ServiceAlias } from './service-catalog';

type TrendMetric='events'|'sessions'|'users'|'share';
@Component({
  selector:'app-service-usage-history',standalone:true,imports:[CommonModule,FormsModule],
  templateUrl:'./service-usage-history.component.html',
  styleUrls:['../event-explorer/event-explorer.component.css','./service-usage.component.css']
})
export class ServiceUsageHistoryComponent implements OnChanges,OnDestroy {
  @Input() usage?:ServiceUsageReport;
  @Input() catalog:ServiceAlias[]=[];
  identifier='';
  metric:TrendMetric='events';
  loading=false;error='';
  report?:ServiceUsageHistoryReport;
  private subscription?:Subscription;
  constructor(private readonly dashboard:DashboardService){}
  ngOnChanges(changes:SimpleChanges):void{
    if(changes['usage']){
      this.subscription?.unsubscribe();this.loading=false;this.report=undefined;this.error='';
      this.identifier=this.options[0]?.identifier??'';
    }
  }
  ngOnDestroy():void{this.subscription?.unsubscribe();}
  private alias(identifier:string):ServiceAlias|undefined{
    const u=this.usage;
    return u?this.catalog.find(a=>a.platform===u.platform&&a.event===u.event&&a.parameter===u.key&&a.identifier===identifier):undefined;
  }
  get options(){
    return (this.usage?.rows??[]).filter(r=>r.kind==='SERVICE').sort((a,b)=>b.events-a.events||a.label.localeCompare(b.label))
      .map(r=>{const alias=this.alias(r.label);return {identifier:r.label,label:alias?alias.serviceName+' ('+r.label+')':r.label,events:r.events};});
  }
  get canRun():boolean{return !this.loading&&!!this.usage&&this.options.some(o=>o.identifier===this.identifier);}
  changeIdentifier(value:string):void{this.identifier=value;this.report=undefined;this.error='';}
  load():void{
    if(!this.canRun||!this.usage)return;
    const u=this.usage;this.loading=true;this.report=undefined;this.error='';
    this.subscription=this.dashboard.loadServiceUsageHistory({platform:u.platform,event:u.event,key:u.key,identifier:this.identifier,
      from:u.windowStartUtc,to:u.windowEndUtc}).subscribe({next:r=>{this.report=r;this.loading=false;},
      error:err=>{this.loading=false;this.error=analyticsErrorMessage(err);}});
  }
  get title():string{return this.alias(this.identifier)?.serviceName??this.identifier;}
  get points():ServiceUsageHistoryPoint[]{return this.report?.rows??[];}
  get totalEvents():number{return this.points.reduce((s,p)=>s+p.events,0);}
  get matchedEvents():number{return this.points.reduce((s,p)=>s+p.matchedEvents,0);}
  get allEvents():number{return this.points.reduce((s,p)=>s+p.totalEvents,0);}
  get coverage():number|null{return this.allEvents?100*this.matchedEvents/this.allEvents:null;}
  get usageShare():number|null{return this.matchedEvents?100*this.totalEvents/this.matchedEvents:null;}
  share(p:ServiceUsageHistoryPoint):number|null{return p.matchedEvents?100*p.events/p.matchedEvents:null;}
  value(p:ServiceUsageHistoryPoint):number|null{return this.metric==='share'?this.share(p):p[this.metric];}
  get chartWidth():number{return Math.max(400,this.points.length*76);}
  get maximum():number{return this.metric==='share'?100:Math.max(4,Math.ceil(Math.max(0,...this.points.map(p=>this.value(p)??0))/4)*4);}
  get ticks():number[]{return [1,.75,.5,.25,0].map(r=>r*this.maximum);}
  get snapshotRow(){return this.usage?.rows.find(r=>r.kind==='SERVICE'&&r.label===this.identifier);}
  get reportLagMinutes():number|null{if(!this.report)return null;const lag=(Date.parse(this.report.generatedAtUtc)-Date.parse(this.report.windowEndUtc))/60000;return Number.isFinite(lag)&&lag>=0?lag:null;}
  barHeight(p:ServiceUsageHistoryPoint):number{return 100*(this.value(p)??0)/this.maximum;}
  get metricLabel():string{return {events:'Observed events',sessions:'Distinct sessions per bucket',users:'Distinct users per bucket',share:'Share of matched events (%)'}[this.metric];}
  tooltip(p:ServiceUsageHistoryPoint):string{
    const value=this.value(p);
    return new Date(p.startUtc).toLocaleString()+' – '+new Date(p.endUtc).toLocaleString()+' · '+this.metricLabel+': '+(value===null?'Unavailable':value.toLocaleString(undefined,{maximumFractionDigits:2}));
  }
  get peak():ServiceUsageHistoryPoint|undefined{
    return this.points.reduce<ServiceUsageHistoryPoint|undefined>((best,p)=>!best||p.events>best.events?p:best,undefined);
  }
  get usageSnapshotEvents():number|undefined{return this.usage?.rows.find(r=>r.kind==='SERVICE'&&r.label===this.identifier)?.events;}
  get snapshotChanged():boolean{return !!this.report&&this.usageSnapshotEvents!==this.totalEvents;}
  get partialLastBucket():boolean{
    const p=this.points[this.points.length-1];return !!p&&!!this.report&&Date.parse(p.endUtc)-Date.parse(p.startUtc)<this.report.bucketSeconds*1000;
  }
}
