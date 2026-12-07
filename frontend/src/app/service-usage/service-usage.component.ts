import { CommonModule } from '@angular/common';
import { Component, Input, OnInit, OnChanges, OnDestroy } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Subscription } from 'rxjs';
import { DashboardService } from '../dashboard.service';
import { analyticsErrorMessage } from '../analytics-error';
import { ExplorerReport, Platform, ServiceUsageReport, ServiceUsageRow } from '../metric.model';

import { aliasIndex, CATALOG_TEMPLATE, findAlias, parseCatalog, ServiceAlias } from './service-catalog';
import { ServiceComparisonComponent } from './service-comparison.component';
import { ServiceLifecycleComponent } from './service-lifecycle.component';
import { ServiceSessionJourneyComponent } from './service-session-journey.component';
import { ServiceUsageHistoryComponent } from './service-usage-history.component';
import { CatalogSnapshot, ServiceCatalogApi } from './service-catalog.api';

type SortKey='label'|'events'|'sessions'|'users';
@Component({
  selector:'app-service-usage',standalone:true,imports:[CommonModule,FormsModule,ServiceComparisonComponent,ServiceLifecycleComponent,ServiceSessionJourneyComponent,ServiceUsageHistoryComponent],
  templateUrl:'./service-usage.component.html',styleUrls:['../event-explorer/event-explorer.component.css','./service-usage.component.css']
})
export class ServiceUsageComponent implements OnInit,OnChanges,OnDestroy {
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
  private readonly catalogStorageKey='observability.service-catalog.v1';
  catalog:ServiceAlias[]=[];
  private index=aliasIndex([]);
  catalogError='';
  catalogNotice='';
  catalogLoading=false;
  catalogRevision?:number;
  catalogUpdatedAt?:string|null;
  catalogWritable=false;
  legacyAvailable=false;
  private catalogSubscription?:Subscription;
  private destroyed=false;
  constructor(private readonly dashboard:DashboardService,private readonly catalogApi:ServiceCatalogApi){}
  ngOnInit():void{
    try{this.legacyAvailable=!!localStorage.getItem(this.catalogStorageKey);}catch{/* storage unavailable */}
    this.reloadCatalog();
  }
  private applyCatalog(snapshot:CatalogSnapshot):void{
    this.catalog=snapshot.aliases;this.index=aliasIndex(snapshot.aliases);this.page=0;
    this.catalogRevision=snapshot.revision;this.catalogUpdatedAt=snapshot.updatedAtUtc;
    this.catalogWritable=snapshot.writable;
  }
  reloadCatalog():void{
    if(this.catalogLoading)return;
    this.catalogLoading=true;this.catalogError='';this.catalogNotice='';
    this.catalogSubscription=this.catalogApi.read().subscribe({
      next:snapshot=>{this.applyCatalog(snapshot);this.catalogLoading=false;},
      error:()=>{
        this.catalogLoading=false;this.catalogWritable=false;
        this.catalogError='Central catalog unavailable. Reload before importing. Previously loaded mappings, if any, are not confirmed current.';
      }
    });
  }
  get canImport():boolean{return this.catalogWritable&&this.catalogRevision!==undefined&&!this.catalogLoading;}
  async importCatalog(event:Event):Promise<void>{
    const input=event.target as HTMLInputElement,file=input.files?.[0];
    input.value='';
    if(!file||!this.canImport)return;
    this.catalogError='';this.catalogNotice='';this.catalogLoading=true;
    try{
      if(file.size>2000000)throw new Error('CSV exceeds the 2 MB file limit.');
      const csv=await file.text();
      if(this.destroyed)return;
      const rows=parseCatalog(csv);
      this.catalogLoading=false;
      this.saveCatalog(rows);
    }catch(error){
      if(!this.destroyed){
        this.catalogLoading=false;
        this.catalogError=error instanceof Error?error.message:'Catalog import failed.';
      }
    }
  }
  migrateLegacy():void{
    if(!this.canImport||this.catalogRevision!==0)return;
    try{
      const saved=localStorage.getItem(this.catalogStorageKey);
      if(!saved)throw new Error('No saved browser catalog found.');
      this.saveCatalog(parseCatalog(saved));
    }catch(error){this.catalogError=error instanceof Error?error.message:'Could not read browser catalog.';}
  }
  private saveCatalog(rows:ServiceAlias[]):void{
    if(!this.canImport||this.catalogRevision===undefined)return;
    if(!window.confirm('Save '+rows.length+' mappings to the shared database? This replaces the current central catalog for all users.'))return;
    this.catalogLoading=true;this.catalogError='';this.catalogNotice='';
    this.catalogSubscription=this.catalogApi.replace(this.catalogRevision,rows).subscribe({
      next:snapshot=>{
        this.applyCatalog(snapshot);this.catalogLoading=false;
        this.catalogNotice='Catalog saved centrally. All users can load this revision.';
      },
      error:err=>{
        this.catalogLoading=false;
        this.catalogWritable=false;
        this.catalogError=err.status===409?'Another user updated the catalog. Reload and review before replacing it.'
          :err.status===403?'Catalog editing is not authorized for this session.'
          :err.status===400?'The server rejected the catalog. Check identifier formats and duplicates.'
          :'Save could not be confirmed. Reload the catalog before trying again.';
      }
    });
  }
  downloadTemplate():void{
    const url=URL.createObjectURL(new Blob([CATALOG_TEMPLATE],{type:'text/csv;charset=utf-8'}));
    const link=document.createElement('a');link.href=url;link.download='service-catalog-template.csv';link.click();
    setTimeout(()=>URL.revokeObjectURL(url),1000);
  }
  alias(row:ServiceUsageRow):ServiceAlias|undefined{return this.report?findAlias(this.index,this.report,row.label):undefined;}
  get mappedEvents():number{return this.serviceRows.reduce((sum,r)=>sum+(this.alias(r)?r.events:0),0);}
  get unmappedIds():number{return this.serviceRows.filter(r=>!this.alias(r)).length;}

  ngOnChanges():void{this.cancel();this.event='';this.key='';this.search='';this.page=0;}
  ngOnDestroy():void{this.destroyed=true;this.subscription?.unsubscribe();this.catalogSubscription?.unsubscribe();}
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
    return this.serviceRows.filter(r=>(r.label+' '+(this.alias(r)?.serviceCode??'')+' '+(this.alias(r)?.serviceName??'')).toUpperCase().includes(q)).sort((a,b)=>{
      const delta=this.sort==='label'?a.label.localeCompare(b.label):a[this.sort]-b[this.sort];
      return (this.descending?-delta:delta)||a.label.localeCompare(b.label);
    });
  }
  get visibleRows():ServiceUsageRow[]{return this.filteredRows.slice(this.page*this.pageSize,(this.page+1)*this.pageSize);}
  get pageCount():number{return Math.max(1,Math.ceil(this.filteredRows.length/this.pageSize));}
  setSort(key:SortKey):void{this.descending=this.sort===key?!this.descending:key!=='label';this.sort=key;this.page=0;}
  sortMark(key:SortKey):string{return this.sort===key?(this.descending?' ↓':' ↑'):'';}
}
