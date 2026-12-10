import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Component, Input, OnChanges, OnDestroy } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Subscription } from 'rxjs';

interface RumPoint {label:string;value:number|null;}
interface RumKpi {key:string;label:string;group:string;metric:string;unit?:string;aggregation:string;split:string;status:string;diagnostic?:string;selector?:string;rows:RumPoint[];}
interface RumDashboard {platform:string;application:string;windowStartUtc:string;windowEndUtc:string;generatedAtUtc:string;metrics:RumKpi[];}

@Component({
  selector:'app-rum-monitoring',standalone:true,imports:[CommonModule,FormsModule],
  templateUrl:'./rum-monitoring.component.html',styleUrls:['./rum-monitoring.component.css']
})
export class RumMonitoringComponent implements OnChanges,OnDestroy {
  @Input() platform='WEB';
  @Input() application='';
  @Input() applicationName='';
  minutes=60;loading=false;error='';report?:RumDashboard;
  private request?:Subscription;
  constructor(private readonly http:HttpClient){}
  ngOnChanges():void{this.reset();}
  ngOnDestroy():void{this.request?.unsubscribe();}
  reset():void{this.request?.unsubscribe();this.report=undefined;this.loading=false;this.error='';}
  load():void{
    if(!this.application||this.loading)return;
    this.reset();this.loading=true;
    this.request=this.http.get<RumDashboard>('/api/v1/rum-dashboard',{params:{platform:this.platform,application:this.application,minutes:this.minutes}}).subscribe({
      next:r=>{this.report=r;this.loading=false;},
      error:e=>{this.loading=false;this.error=e.status===429?'Report cooldown: retry after 30 seconds.':e.status===503?'Enable DYNATRACE_RUM_ENABLED on the backend.':'RUM dashboard unavailable.';}
    });
  }
  get metrics():RumKpi[]{return this.report?.metrics??[];}
  get cards():RumKpi[]{return this.metrics.filter(m=>!m.split);}
  get available():number{return this.metrics.filter(m=>m.status==='OK').length;}
  metric(key:string):RumKpi|undefined{return this.metrics.find(m=>m.key===key);}
  value(key:string,label='All'):number|null{return this.metric(key)?.rows.find(r=>r.label===label)?.value??null;}
  get versions():string[]{
    const labels=new Set<string>();
    for(const m of this.metrics.filter(m=>m.split))for(const row of m.rows)labels.add(row.label);
    return [...labels].sort((a,b)=>(this.value('versionSessions',b)??-1)-(this.value('versionSessions',a)??-1)||a.localeCompare(b));
  }
  get sessionCoverage():boolean{
    const total=this.value('sessions'), rows=this.metric('versionSessions')?.rows??[];
    return total!==null&&total>0&&rows.length>0&&rows.every(r=>r.value!==null)&&rows.reduce((s,r)=>s+(r.value??0),0)===total;
  }
  adoption(version:string):number|null{
    const value=this.value('versionSessions',version),total=this.value('sessions');
    return this.sessionCoverage&&value!==null&&total!==null?100*value/total:null;
  }
  display(value:number|null,unit?:string):string{
    if(value===null)return '—';
    const factors:Record<string,number>={MicroSecond:0.001,NanoSecond:0.000001,Second:1000,MilliSecond:1};
    return (value*(unit&&factors[unit]!==undefined?factors[unit]:1)).toLocaleString(undefined,{maximumFractionDigits:3});
  }
  unit(unit?:string):string{
    return ['MicroSecond','NanoSecond','Second','MilliSecond'].includes(unit??'')?'ms':unit==='Unspecified'?'':unit??'';
  }
}
