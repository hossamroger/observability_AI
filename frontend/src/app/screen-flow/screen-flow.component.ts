import { CommonModule } from '@angular/common';
import { Component, Input, OnChanges, OnDestroy, SimpleChanges } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Subscription } from 'rxjs';
import { DashboardService } from '../dashboard.service';
import { ApplicationRange, ExplorerReport, Platform, ScreenFlowReport, ScreenFlowRow } from '../metric.model';

type FlowView='TRANSITION'|'SCREEN'|'ENGAGEMENT';
type SortKey='observations'|'sessions'|'terminal'|'totalMs'|'averageMs'|'p95Ms'|'label';

@Component({
  selector:'app-screen-flow',standalone:true,imports:[CommonModule,FormsModule],
  templateUrl:'./screen-flow.component.html',styleUrls:['./screen-flow.component.css']
})
export class ScreenFlowComponent implements OnChanges,OnDestroy {
  @Input() platform:Platform='ANDROID';
  @Input() period=30;
  @Input() range?:ApplicationRange;
  @Input() discovery?:ExplorerReport;
  report?:ScreenFlowReport;
  loading=false;
  error='';
  view:FlowView='TRANSITION';
  version='';
  search='';
  direction:'ANY'|'FROM'|'TO'='ANY';
  sort:SortKey='observations';
  descending=true;
  page=0;
  readonly pageSize=20;
  private subscription?:Subscription;

  constructor(private readonly dashboard:DashboardService){}
  ngOnChanges(changes:SimpleChanges):void {
    if(changes['range']||changes['period']||changes['discovery']){
      this.subscription?.unsubscribe();this.report=undefined;this.loading=false;this.error='';
    }
    if(changes['platform']||changes['range']||changes['period']||changes['discovery']){
      this.page=0;this.version='';this.search='';
    }
  }
  ngOnDestroy():void {this.subscription?.unsubscribe();}
  load():void {
    if(this.loading)return;
    this.loading=true;this.error='';
    const window=this.discovery??this.range;
    const params:Record<string,string>=window?{from:window.windowStartUtc,to:window.windowEndUtc}:{minutes:String(this.period)};
    this.subscription=this.dashboard.loadScreenFlow(params).subscribe({
      next:report=>{this.report=report;this.loading=false;this.page=0;this.version='';},
      error:err=>{
        this.loading=false;
        this.error=err.status===429?'Another analytics report is running or the shared cooldown has not elapsed.'
          :err.status===503?'On-demand analytics is disabled.'
          :'Screen flow report failed. Try a shorter period or check the BigQuery reporting logs.';
      }
    });
  }
  decode(label:string):string{return label.startsWith('v_')?label.slice(2):label==='unknown'?'Unknown / excluded':label;}
  screenName(label:string,detail:string):string {
    return label==='unknown'&&detail!=='unknown'?this.decode(detail):this.decode(label);
  }
  get platformRows():ScreenFlowRow[]{return (this.report?.rows??[]).filter(r=>r.platform===this.platform);}
  get versions():string[]{return [...new Set(this.platformRows.filter(r=>r.kind===this.view&&r.version).map(r=>r.version))]
    .sort((a,b)=>this.decode(a).localeCompare(this.decode(b),undefined,{numeric:true}));}
  get quality():ScreenFlowRow|undefined{return this.platformRows.find(r=>r.kind==='QUALITY');}
  get missingKey():ScreenFlowRow|undefined{return this.platformRows.find(r=>r.kind==='MISSING_KEY');}
  get matchedRows():ScreenFlowRow[]{
    const query=this.search.trim().toLowerCase();
    return this.platformRows.filter(r=>r.kind===this.view&&r.version===this.version).filter(r=>{
      const from=(this.decode(r.label)+' '+this.decode(r.detail)).toLowerCase().includes(query);
      const to=(this.decode(r.nextLabel)+' '+this.decode(r.nextDetail)).toLowerCase().includes(query);
      return this.view!=='TRANSITION'?from:this.direction==='FROM'?from:this.direction==='TO'?to:from||to;
    }).sort((a,b)=>{
      const delta=this.sort==='label'?this.screenName(a.label,a.detail).localeCompare(this.screenName(b.label,b.detail)):
        ((a[this.sort]??-1) as number)-((b[this.sort]??-1) as number);
      return (this.descending?-delta:delta)||a.label.localeCompare(b.label)||a.detail.localeCompare(b.detail)
        ||a.nextLabel.localeCompare(b.nextLabel)||a.nextDetail.localeCompare(b.nextDetail);
    });
  }
  get visibleRows():ScreenFlowRow[]{return this.matchedRows.slice(this.page*this.pageSize,(this.page+1)*this.pageSize);}
  get pageCount():number{return Math.max(1,Math.ceil(this.matchedRows.length/this.pageSize));}
  changeView(view:FlowView):void{
    this.view=view;this.version='';this.page=0;this.sort='observations';this.descending=true;
  }
  setSort(key:SortKey):void{
    this.descending=this.sort===key?!this.descending:key!=='label';this.sort=key;this.page=0;
  }
  sortMark(key:SortKey):string{return this.sort===key?(this.descending?' ↓':' ↑'):'';}
  seconds(ms:number|null):number|null{return ms===null?null:ms/1000;}
  percent(n:number,d:number):number|null{return d>0?100*n/d:null;}
  trackRow(_index:number,row:ScreenFlowRow):string{return [row.kind,row.label,row.detail,row.nextLabel,row.nextDetail,row.version].join('|');}
}
