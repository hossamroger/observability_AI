import { CommonModule } from '@angular/common';
import { Component, Input, OnChanges, OnDestroy } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Subscription } from 'rxjs';
import { DashboardService } from '../dashboard.service';
import { analyticsErrorMessage } from '../analytics-error';
import { ExplorerReport, Platform, ServiceUsageReport, ServiceUsageRow } from '../metric.model';

type SortKey='label'|'events'|'sessions'|'users';
@Component({
  selector:'app-service-usage',standalone:true,imports:[CommonModule,FormsModule],
  templateUrl:'./service-usage.component.html',styleUrls:['../event-explorer/event-explorer.component.css','./service-usage.component.css']
})
export class ServiceUsageComponent implements OnChanges,OnDestroy {
  @Input() platform:Platform='WEB';
  @Input() discovery!:ExplorerReport;
  event='';
  key='';
  search='';
  page=0;
  readonly pageSize=20;
  sort:SortKey='events';
  descending=true;
  loading=false;
  error='';
  report?:ServiceUsageReport;
  private subscription?:Subscription;
  constructor(private readonly dashboard:DashboardService){}
  ngOnChanges():void{this.cancel();this.event='';this.key='';this.search='';this.page=0;}
  ngOnDestroy():void{this.subscription?.unsubscribe();}
  private cancel():void{this.subscription?.unsubscribe();this.report=undefined;this.loading=false;this.error='';this.page=0;}
  private get candidates(){
    return (this.discovery?.rows??[]).filter(r=>r.platform===this.platform&&r.kind==='PARAMETER'
      &&/^v_[A-Za-z_][A-Za-z0-9_]{0,63}$/.test(r.label)
      &&/^v_(service|workflow|process|bpmn|application)[A-Za-z0-9_]{0,55}$/i.test(r.detail));
  }
  get events():string[]{return [...new Set(this.candidates.map(r=>r.label.slice(2)))].sort();}
  get keys():{name:string;events:number}[]{return this.candidates.filter(r=>r.label==='v_'+this.event)
    .map(r=>({name:r.detail.slice(2),events:r.events})).sort((a,b)=>b.events-a.events||a.name.localeCompare(b.name));}
  chooseEvent(event:string):void{this.cancel();this.event=event;this.key='';}
  chooseKey(key:string):void{this.cancel();this.key=key;}
  get canRun():boolean{return !!this.discovery&&this.events.includes(this.event)&&this.keys.some(k=>k.name===this.key)&&!this.loading;}
  load():void{
    if(!this.canRun)return;
    this.loading=true;this.error='';this.report=undefined;this.page=0;
    this.subscription=this.dashboard.loadServiceUsage({platform:this.platform,event:this.event,key:this.key,
      from:this.discovery.windowStartUtc,to:this.discovery.windowEndUtc}).subscribe({
      next:result=>{this.report=result;this.loading=false;},
      error:err=>{this.loading=false;this.error=analyticsErrorMessage(err);}
    });
  }
  get total():ServiceUsageRow|undefined{return this.report?.rows.find(r=>r.kind==='TOTAL');}
  get serviceRows():ServiceUsageRow[]{return (this.report?.rows??[]).filter(r=>r.kind==='SERVICE');}
  count(label:string):number{return this.report?.rows.find(r=>r.kind==='QUALITY'&&r.label===label)?.events??0;}
  share(count:number):number|null{return this.total&&this.total.events>0?count*100/this.total.events:null;}
  get qualityRows(){return [
    {label:'Supported identifier format',count:this.count('MATCHED')},
    {label:'Missing / blank',count:this.count('MISSING')},
    {label:'Unsupported value format',count:this.count('UNSUPPORTED')},
    {label:'Conflicting values',count:this.count('AMBIGUOUS')}
  ];}
  get filteredRows():ServiceUsageRow[]{
    const q=this.search.trim().toUpperCase();
    return this.serviceRows.filter(r=>r.label.includes(q)).sort((a,b)=>{
      const delta=this.sort==='label'?a.label.localeCompare(b.label):a[this.sort]-b[this.sort];
      return (this.descending?-delta:delta)||a.label.localeCompare(b.label);
    });
  }
  get visibleRows():ServiceUsageRow[]{return this.filteredRows.slice(this.page*this.pageSize,(this.page+1)*this.pageSize);}
  get pageCount():number{return Math.max(1,Math.ceil(this.filteredRows.length/this.pageSize));}
  setSort(key:SortKey):void{this.descending=this.sort===key?!this.descending:key!=='label';this.sort=key;this.page=0;}
  sortMark(key:SortKey):string{return this.sort===key?(this.descending?' ↓':' ↑'):'';}
}
