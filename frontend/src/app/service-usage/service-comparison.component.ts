import { CommonModule } from '@angular/common';
import { Component, Input, OnChanges, OnDestroy } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Subscription } from 'rxjs';
import { DashboardService } from '../dashboard.service';
import { analyticsErrorMessage } from '../analytics-error';
import { ExplorerReport, ServiceUsageReport } from '../metric.model';
import { compareReports, sameWindow, ServiceAlias, ServicePlatform, SERVICE_PLATFORMS } from './service-catalog';

@Component({
  selector:'app-service-comparison',standalone:true,imports:[CommonModule,FormsModule],
  templateUrl:'./service-comparison.component.html',
  styleUrls:['../event-explorer/event-explorer.component.css','./service-usage.component.css']
})
export class ServiceComparisonComponent implements OnChanges,OnDestroy {
  @Input() catalog:ServiceAlias[]=[];
  @Input() discovery!:ExplorerReport;
  @Input() currentReport?:ServiceUsageReport;
  readonly platforms=SERVICE_PLATFORMS;
  selection:Record<ServicePlatform,string>={WEB:'',ANDROID:'',IOS:''};
  reports:Partial<Record<ServicePlatform,ServiceUsageReport>>={};
  loading?:ServicePlatform;
  error='';
  confirmed=false;
  search='';
  page=0;
  private subscription?:Subscription;
  constructor(private readonly dashboard:DashboardService){}
  ngOnChanges(changes:import('@angular/core').SimpleChanges):void{
    if(changes['catalog']||changes['discovery']){
      this.subscription?.unsubscribe();this.loading=undefined;this.error='';this.reports={};
      this.selection={WEB:'',ANDROID:'',IOS:''};this.confirmed=false;this.page=0;
    }
  }
  ngOnDestroy():void{this.subscription?.unsubscribe();}
  options(platform:ServicePlatform):{value:string;label:string}[]{
    const pairs=new Set<string>();
    const observed=new Set(this.discovery.rows.filter(r=>r.platform===platform&&r.kind==='PARAMETER')
      .map(r=>r.label+'|'+r.detail));
    for(const a of this.catalog){
      if(a.platform===platform&&observed.has('v_'+a.event+'|v_'+a.parameter))
        pairs.add(a.event+'|'+a.parameter);
    }
    return [...pairs].sort().map(value=>({value,label:value.replace('|',' / ')}));
  }
  choose(platform:ServicePlatform,value:string):void{
    this.selection[platform]=value;delete this.reports[platform];this.confirmed=false;this.page=0;this.error='';
  }
  get canReuse():boolean{
    const report=this.currentReport;
    return !!report&&!this.loading&&sameWindow(report,this.discovery)&&this.platforms.includes(report.platform as ServicePlatform)
      &&this.options(report.platform as ServicePlatform).some(o=>o.value===report.event+'|'+report.key);
  }
  reuse():void{
    if(!this.canReuse||!this.currentReport)return;
    const r=this.currentReport,p=r.platform as ServicePlatform;
    this.choose(p,r.event+'|'+r.key);this.reports[p]=r;
  }
  load(platform:ServicePlatform):void{
    if(this.loading||!this.options(platform).some(o=>o.value===this.selection[platform]))return;
    const [event,key]=this.selection[platform].split('|');
    this.loading=platform;this.error='';delete this.reports[platform];this.confirmed=false;this.page=0;
    this.subscription=this.dashboard.loadServiceUsage({platform,event,key,from:this.discovery.windowStartUtc,to:this.discovery.windowEndUtc}).subscribe({
      next:r=>{
        this.loading=undefined;
        if(r.platform!==platform||r.event!==event||r.key!==key||!sameWindow(r,this.discovery)){
          this.error='Report definition or window does not match. Results were excluded.';return;
        }
        this.reports[platform]=r;
      },error:err=>{this.loading=undefined;this.error=analyticsErrorMessage(err);}
    });
  }
  get result(){return compareReports(this.catalog,this.reports,this.discovery);}
  get loadedCount():number{return this.platforms.filter(p=>!!this.reports[p]).length;}
  get filteredRows(){
    const q=this.search.trim().toLowerCase();
    return this.result.rows.filter(r=>(r.code+' '+r.name).toLowerCase().includes(q));
  }
  get visibleRows(){return this.filteredRows.slice(this.page*20,(this.page+1)*20);}
  get pageCount(){return Math.max(1,Math.ceil(this.filteredRows.length/20));}
}
