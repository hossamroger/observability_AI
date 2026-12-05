import { CommonModule } from '@angular/common';
import { Component, Input, OnChanges, OnDestroy, SimpleChanges } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Subscription } from 'rxjs';
import { DashboardService } from '../dashboard.service';
import { JourneyBuilderComponent } from '../journey-builder/journey-builder.component';
import { ScreenFlowComponent } from '../screen-flow/screen-flow.component';
import { ApplicationRange, ExplorerReport, ExplorerRow, MetricObservation, Platform } from '../metric.model';

type SortKey='label'|'events'|'sessions'|'users';
@Component({
  selector:'app-event-explorer', standalone:true, imports:[CommonModule,FormsModule,JourneyBuilderComponent,ScreenFlowComponent],
  templateUrl:'./event-explorer.component.html',styleUrls:['./event-explorer.component.css']
})
export class EventExplorerComponent implements OnChanges,OnDestroy {
  @Input() platform:Platform='WEB';
  @Input() mode='events';
  @Input() range?:ApplicationRange;
  @Input() metrics:MetricObservation[]=[];
  report?:ExplorerReport;
  loading=false;
  error='';
  period=30;
  search='';
  version='';
  sort:SortKey='events';
  descending=true;
  page=0;
  readonly pageSize=25;
  selectedEvent='';
  private subscription?:Subscription;

  constructor(private readonly dashboard:DashboardService){}
  ngOnChanges(changes:SimpleChanges):void {
    if(changes['range']){
      this.subscription?.unsubscribe();
      this.report=undefined;this.loading=false;this.error='';
    }
    if(changes['mode']||changes['platform']||changes['range']){
      this.search='';this.version='';this.page=0;this.selectedEvent='';
    }
  }
  ngOnDestroy():void {this.subscription?.unsubscribe();}
  load():void {
    if(this.loading)return;
    this.error='';this.loading=true;
    const params:Record<string,string>=this.range
      ? {from:this.range.windowStartUtc,to:this.range.windowEndUtc}
      : {minutes:String(this.period)};
    this.subscription=this.dashboard.loadApplicationExplorer(params).subscribe({
      next:report=>{this.report=report;this.loading=false;this.page=0;this.version='';this.selectedEvent='';},
      error:err=>{this.loading=false;this.error=err.status===429?'Reporting cooldown: another report is running or the cooldown has not elapsed.'
        :err.status===503?'On-demand analytics is disabled.'
        :'Explorer report failed. Try a shorter window; the query byte limit, result size limit or export availability may have been reached.';}
    });
  }
  decode(label:string):string {return label.startsWith('v_')?label.slice(2):label==='unknown'?'Unknown / excluded label':label;}
  get platformRows():ExplorerRow[]{return (this.report?.rows??[]).filter(r=>r.platform===this.platform);}
  get versions():string[]{return [...new Set(this.platformRows.filter(r=>r.kind==='SCREEN'&&r.version).map(r=>r.version))].sort((a,b)=>this.decode(a).localeCompare(this.decode(b),undefined,{numeric:true}));}
  get eventRows():ExplorerRow[]{return this.platformRows.filter(r=>r.kind==='EVENT');}
  get screenRows():ExplorerRow[]{return this.platformRows.filter(r=>r.kind==='SCREEN'&&r.version===this.version);}
  get filteredRows():ExplorerRow[]{
    const query=this.search.trim().toLowerCase();
    const rows=(this.mode==='screens'?this.screenRows:this.eventRows).filter(r=>(this.decode(r.label)+' '+this.decode(r.detail)).toLowerCase().includes(query));
    return rows.sort((a,b)=>{
      const delta=this.sort==='label'?this.decode(a.label).localeCompare(this.decode(b.label)):a[this.sort]-b[this.sort];
      return (this.descending?-delta:delta)||a.label.localeCompare(b.label)||a.detail.localeCompare(b.detail);
    });
  }
  get pageCount():number{return Math.max(1,Math.ceil(this.filteredRows.length/this.pageSize));}
  get visibleRows():ExplorerRow[]{return this.filteredRows.slice(this.page*this.pageSize,(this.page+1)*this.pageSize);}
  setSort(key:SortKey):void {this.descending=this.sort===key?!this.descending:key!=='label';this.sort=key;this.page=0;}
  changePeriod(value:number):void {this.period=value;this.report=undefined;this.error='';this.page=0;this.selectedEvent='';}
  get parameters():ExplorerRow[]{return this.platformRows.filter(r=>r.kind==='PARAMETER'&&r.label===this.selectedEvent).sort((a,b)=>b.events-a.events||a.detail.localeCompare(b.detail));}
  get selectedEventRow():ExplorerRow|undefined{return this.eventRows.find(r=>r.label===this.selectedEvent);}
  metric(key:string):number|undefined{
    const row=this.metrics.find(m=>m.platform===this.platform&&m.sourceSystem==='BIGQUERY'&&m.serviceName==='GA4_INTRADAY'&&m.metricName===key);
    return row?.metricValue;
  }
  get metricWindow():MetricObservation|undefined{return this.metrics.find(m=>m.platform===this.platform&&m.sourceSystem==='BIGQUERY'&&m.serviceName==='GA4_INTRADAY');}
  get mobile():boolean{return this.platform==='ANDROID'||this.platform==='IOS';}
  get paymentRows():{label:string;key:string}[]{
    return [{label:'Initiated events',key:'payment_initiated_events'},{label:'Purchase events',key:'purchase_events'},{label:'Failure events',key:'payment_failure_events'},{label:'Matched duration samples',key:'payment_to_purchase_samples'}];
  }
  get startupRows():{label:string;key:string}[]{
    return [{label:'Eligible sessions',key:'session_start_eligible_sessions'},{label:'First tracked screen',key:'session_to_first_screen_samples'},{label:'Home tracked',key:'session_to_home_samples'}];
  }
  get candidateEvents():ExplorerRow[]{
    return this.eventRows.filter(row=>/login|auth|uae.?pass|payment|purchase|checkout|service|application|submit|workflow|transaction|register|sign.?in|sign.?up/i.test(this.decode(row.label))).sort((a,b)=>b.events-a.events);
  }
  trackRow(index:number,row:ExplorerRow):string{return [row.kind,row.label,row.detail,row.version].join('|');}
}
