import { CommonModule } from '@angular/common';
import { Component, Input, OnChanges, OnDestroy, SimpleChanges } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Subscription } from 'rxjs';
import { DashboardService } from '../dashboard.service';
import { analyticsErrorMessage } from '../analytics-error';
import { ExplorerReport, Platform, ServiceSessionReport, ServiceSessionRow } from '../metric.model';
import { ServiceAlias } from './service-catalog';
import { discoverEvents, EventKeys, isServiceKey } from './lifecycle-discovery';

@Component({
  selector:'app-service-session-journey',standalone:true,imports:[CommonModule,FormsModule],
  templateUrl:'./service-session-journey.component.html',
  styleUrls:['../event-explorer/event-explorer.component.css','./service-usage.component.css']
})
export class ServiceSessionJourneyComponent implements OnChanges,OnDestroy {
  @Input() platform:Platform='WEB';
  @Input() discovery!:ExplorerReport;
  @Input() catalog:ServiceAlias[]=[];
  definitions:EventKeys[]=[];
  startEvent='';outcomeEvent='';serviceKey='';followupMinutes=15;
  loading=false;error='';search='';page=0;report?:ServiceSessionReport;
  private subscription?:Subscription;
  constructor(private readonly dashboard:DashboardService){}
  ngOnChanges(changes:SimpleChanges):void{
    if(changes['platform']||changes['discovery']){
      this.subscription?.unsubscribe();this.loading=false;this.invalidate();
      this.definitions=discoverEvents(this.discovery?.rows??[],this.platform);
      this.startEvent=this.startOptions.some(e=>e.name==='service_card_click')?'service_card_click':'';
      this.serviceKey=this.serviceOptions.includes('service_id')?'service_id':this.serviceOptions.length===1?this.serviceOptions[0]:'';
      this.outcomeEvent='';this.search='';
    }
  }
  ngOnDestroy():void{this.subscription?.unsubscribe();}
  get startOptions():EventKeys[]{return this.definitions.filter(e=>e.parameters.some(p=>isServiceKey(p.key)));}
  get outcomeOptions():EventKeys[]{return this.definitions.filter(e=>e.name!==this.startEvent);}
  get serviceOptions():string[]{return (this.definitions.find(e=>e.name===this.startEvent)?.parameters??[]).map(p=>p.key).filter(isServiceKey);}
  get enoughWindow():boolean{return !!this.discovery&&Date.parse(this.discovery.windowEndUtc)-Date.parse(this.discovery.windowStartUtc)>this.followupMinutes*60000;}
  get canRun():boolean{return !this.loading&&this.enoughWindow&&this.startOptions.some(e=>e.name===this.startEvent)
    &&this.outcomeOptions.some(e=>e.name===this.outcomeEvent)&&this.serviceOptions.includes(this.serviceKey);}
  chooseStart(value:string):void{
    this.startEvent=value;if(this.outcomeEvent===value)this.outcomeEvent='';
    this.serviceKey=this.serviceOptions.includes('service_id')?'service_id':this.serviceOptions.length===1?this.serviceOptions[0]:'';
    this.invalidate();
  }
  invalidate():void{this.report=undefined;this.error='';this.page=0;}
  load():void{
    if(!this.canRun)return;
    this.loading=true;this.invalidate();
    this.subscription=this.dashboard.loadServiceSessionJourney({from:this.discovery.windowStartUtc,to:this.discovery.windowEndUtc,
      platform:this.platform,startEvent:this.startEvent,outcomeEvent:this.outcomeEvent,serviceKey:this.serviceKey,
      followupMinutes:this.followupMinutes}).subscribe({next:r=>{this.report=r;this.loading=false;},
        error:err=>{this.loading=false;this.error=analyticsErrorMessage(err);}});
  }
  get services():ServiceSessionRow[]{return (this.report?.rows??[]).filter(r=>r.kind==='SERVICE');}
  get quality():ServiceSessionRow[]{return (this.report?.rows??[]).filter(r=>r.kind==='QUALITY');}
  total(key:'sessions'|'events'|'reached'|'notReached'|'observing'):number{return this.services.reduce((sum,r)=>sum+r[key],0);}
  rate(reached:number,notReached:number):number|null{return reached+notReached?100*reached/(reached+notReached):null;}
  alias(row:ServiceSessionRow):ServiceAlias|undefined{
    const r=this.report;return r?this.catalog.find(a=>a.platform===r.platform&&a.event===r.startEvent&&a.parameter===r.serviceKey&&a.identifier===row.label):undefined;
  }
  get filteredRows():ServiceSessionRow[]{
    const q=this.search.trim().toLowerCase();
    return this.services.filter(r=>(r.label+' '+(this.alias(r)?.serviceCode??'')+' '+(this.alias(r)?.serviceName??'')).toLowerCase().includes(q))
      .sort((a,b)=>b.sessions-a.sessions||a.label.localeCompare(b.label));
  }
  get visibleRows():ServiceSessionRow[]{return this.filteredRows.slice(this.page*20,(this.page+1)*20);}
  get pageCount():number{return Math.max(1,Math.ceil(this.filteredRows.length/20));}
}
