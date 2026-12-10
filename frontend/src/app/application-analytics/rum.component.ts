import { RumMonitoringComponent } from './rum-monitoring.component';
import { CommonModule } from '@angular/common';
import { Component, Input, OnChanges, OnDestroy } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';
import { Subscription } from 'rxjs';
interface RumApp {id:string;name:string;type:string;}
interface RumMetric {id:string;name:string;unit:string;aggregations:string[];defaultAggregation?:{type:string};dimensions?:{key:string;name:string}[];}
interface RumDescriptor {defaultAggregation?:{type:string};transformations?:string[];metricId:string;unit:string;aggregationTypes:string[];dimensionDefinitions:{key:string;name:string}[];}
interface RumDiscovery {applications:RumApp[];metrics:RumMetric[];generatedAtUtc:string;}
interface RumRow { selector:string;metric:string;dimensions:(string|null)[];value:number|null; }
interface RumReport {application?:string;unit?:string;platform:string;windowStartUtc:string;windowEndUtc:string;generatedAtUtc:string;successfulSelectors:number;configuredSelectors:number;failures:string[];rows:RumRow[];}
@Component({
  selector:'app-rum',standalone:true,imports:[CommonModule,FormsModule,RumMonitoringComponent],
  template: `
    <app-rum-monitoring [platform]="platform" [application]="applicationId" [applicationName]="applicationName"></app-rum-monitoring>
    <section class="service-panel">
      <h2>Application configuration &amp; metric explorer</h2>
      <p>RUM Classic · {{platform}} · independent of GA4. Values use the configured selector's native unit and aggregation.</p>
      <div class="discovery">
        <button type="button" (click)="discover()" [disabled]="discovering">{{discovering?'Discovering…':'Discover applications & metrics'}}</button>
        <p *ngIf="discoveryError" role="alert">{{discoveryError}}</p>
        <ng-container *ngIf="discovery as d">
          <p>{{d.applications.length}} applications · {{d.metrics.length}} metric descriptors · {{d.generatedAtUtc | date:'medium'}}</p>
          <label>Application mapping (browser preference)
            <select [(ngModel)]="applicationId" (ngModelChange)="saveMapping();reset()" [disabled]="loading"><option value="">Select application</option><option *ngFor="let a of applications" [value]="a.id">{{a.name}} ({{a.id}})</option></select>
          </label>
          <p *ngIf="platform!=='WEB'">Confirm the mobile application and OS independently; a mobile entity can contain both operating systems.</p>
          <p>Mapping is saved in this browser and used for scoped reports. Confirm that the selected application belongs to the intended environment.</p>
          <details><summary>Advanced metric explorer</summary>
          <label>Search metrics <input type="search" [(ngModel)]="metricSearch" placeholder="Crash, action, Apdex…"></label>
          <p>{{filteredMetrics.length}} platform-compatible candidates · first 100 shown</p>
          <div class="table-scroll"><table><thead><tr><th>Metric / ID</th><th>Unit</th><th>Aggregations</th><th>Dimensions</th></tr></thead><tbody>
            <tr *ngFor="let m of filteredMetrics.slice(0,100)"><td><button type="button" (click)="selectMetric(m.id)" [disabled]="loading||descriptorLoading">{{m.name}}</button><br><small>{{m.id}}</small></td><td>{{m.unit}}</td><td>{{(m.aggregations||[]).join(', ')}}</td><td><div *ngFor="let dim of m.dimensions || []">{{dim.key}}</div><small *ngIf="!m.dimensions?.length">Open metric to inspect</small></td></tr>
          </tbody></table></div></details>
        </ng-container>
      </div>
      <p *ngIf="descriptorLoading" role="status">Loading metric descriptor…</p>
      <div *ngIf="descriptor as d" class="discovery">
        <h3>{{d.metricId}}</h3><p>Unit: {{d.unit}} · Dimensions: {{dimensionNames}}</p>
        <label>Aggregation <select [(ngModel)]="aggregation" (ngModelChange)="reset()" [disabled]="loading"><option value="">Select aggregation</option><option *ngFor="let a of aggregations" [value]="a">{{a}}</option></select></label>
        <label *ngIf="platform!=='WEB'">OS dimension <select [(ngModel)]="osKey" (ngModelChange)="reset()" [disabled]="loading"><option value="">Select OS dimension</option><option *ngFor="let d of osDimensions" [value]="d.key">{{d.key}}</option></select></label>
        <p *ngIf="platform!=='WEB'">OS filter: {{osValue}} · {{osKey==='dt.entity.os'?'resolved by Dynatrace OS entity name':'literal dimension value; verify with the tenant'}}.</p>
        <p *ngIf="!canScope">{{scopeProblem}}</p>
      </div>
      <label>Reporting window <select [(ngModel)]="minutes" (ngModelChange)="reset()" [disabled]="loading"><option *ngFor="let n of [5,15,30,60]" [ngValue]="n">{{n}} minutes</option></select></label>
      <button type="button" (click)="load()" [disabled]="loading||!canScope">{{loading?'Loading…':'Load scoped RUM report'}}</button>
      <p role="alert" *ngIf="error">{{error}}</p>
      <ng-container *ngIf="report as r">
        <p>{{r.windowStartUtc | date:'medium'}} – {{r.windowEndUtc | date:'medium'}} · generated {{r.generatedAtUtc | date:'medium'}}</p>
        <p>Application: {{r.application}} · Native unit: {{r.unit}}</p><p>Successful selectors: {{r.successfulSelectors}} / {{r.configuredSelectors}} · {{r.rows.length}} series</p>
        <p role="alert" *ngIf="r.failures.length">Incomplete report: {{r.failures.join(', ')}}. Missing metrics are not zero.</p>
        <p *ngIf="!r.rows.length">No aggregate values returned.</p>
        <details><summary>Raw metric results</summary><div class="table-scroll"><table class="service-table"><thead><tr><th>Configured selector / metric</th><th>Dimensions (source order)</th><th>Native value</th></tr></thead><tbody>
          <tr *ngFor="let row of r.rows"><td>{{row.selector}}<br><small>{{row.metric}}</small></td><td>{{row.dimensions.join(' / ') || 'All selected dimensions'}}</td><td>{{row.value===null?'Unavailable':(row.value | number:'1.0-3')}}</td></tr>
        </tbody></table></div></details>
      </ng-container>
      <p>Platform and application isolation depend on verified server-side selector filters. Do not compare different metric units or sum distinct counts.</p>
    </section>`,
  styles:[':host{display:block}.service-panel{padding:16px;border:1px solid var(--border);border-radius:8px}.table-scroll{overflow:auto;margin-top:12px}table{width:100%;border-collapse:collapse}td,th{text-align:left;padding:8px;border-bottom:1px solid var(--border);overflow-wrap:anywhere}button{margin-left:8px;border:1px solid var(--border);border-radius:5px;padding:6px 10px;cursor:pointer}label{display:inline-flex;gap:6px;align-items:center;margin:6px 8px 6px 0}select,input{border:1px solid var(--border);border-radius:5px;padding:6px;max-width:100%}.discovery{padding:12px 0;margin-bottom:12px;border-bottom:1px solid var(--border)}']
})
export class RumComponent implements OnChanges,OnDestroy {
  @Input() platform='WEB';
  minutes=30;loading=false;error='';report?:RumReport;
  private request?:Subscription;
  private descriptorRequest?:Subscription;
  descriptor?:RumDescriptor;descriptorLoading=false;aggregation='';osKey='';
  get osValue():string{return this.platform==='IOS'?'iOS':this.platform==='ANDROID'?'Android':'';}
  get osDimensions(){return (this.descriptor?.dimensionDefinitions??[]).filter(d=>/^(os|os[ _.-]?type|operating[ _.-]?system|dt\.os\.type|dt\.entity\.os)$/i.test(d.key));}
  get dimensionNames():string{return (this.descriptor?.dimensionDefinitions??[]).map(d=>d.key).join(', ')||'None';}
  get aggregations():string[]{return (this.descriptor?.aggregationTypes??[]).flatMap(a=>a==='percentile'?['percentile(50)','percentile(95)','percentile(99)']:['auto','value','avg','min','max','sum','count','median'].includes(a)?[a]:[]);}
  get scopeProblem():string {
    const d=this.descriptor;
    if(!d)return 'Select a metric first.';
    if(!this.applications.some(a=>a.id===this.applicationId))return 'Select an application.';
    const keys=(d.dimensionDefinitions??[]).map(x=>x.key);
    if(!keys.some(k=>this.platform==='WEB'?k==='dt.entity.application':['dt.entity.device_application','dt.entity.mobile_application'].includes(k)))return 'This metric has no compatible application dimension.';
    if(!this.aggregations.includes(this.aggregation))return 'Select a supported aggregation.';
    if(!(d.transformations??[]).includes('filter'))return 'This metric does not support filtering.';
    if(this.platform!=='WEB'&&!this.osDimensions.some(x=>x.key===this.osKey))return 'This metric has no supported or selected OS dimension; querying it could mix platforms.';
    return '';
  }
  get canScope():boolean{return !this.scopeProblem;}
  metricCompatible(id:string):boolean{return this.platform==='WEB'?id.startsWith('builtin:apps.web.'):id.startsWith('builtin:apps.mobile.')||id.startsWith('builtin:apps.other.');}
  selectMetric(metric:string):void{
    if(!this.metricCompatible(metric))return;
    this.reset();this.descriptorRequest?.unsubscribe();this.descriptor=undefined;this.aggregation='';this.osKey='';this.descriptorLoading=true;
    this.descriptorRequest=this.http.get<RumDescriptor>('/api/v1/rum-descriptor',{params:{metric}}).subscribe({
      next:d=>{this.descriptor=d;this.descriptorLoading=false;this.aggregation=this.aggregations.includes(d.defaultAggregation?.type??'')?d.defaultAggregation!.type:(this.aggregations[0]??'');this.osKey=this.osDimensions.length===1?this.osDimensions[0].key:'';},
      error:()=>{this.descriptorLoading=false;this.error='Metric descriptor unavailable.';}
    });
  }
  private discoveryRequest?:Subscription;
  discovery?:RumDiscovery;discovering=false;discoveryError='';applicationId='';metricSearch='';
  get applicationName():string{return this.applications.find(a=>a.id===this.applicationId)?.name??'';}
  get applications():RumApp[]{return (this.discovery?.applications??[]).filter(a=>a.type===(this.platform==='WEB'?'APPLICATION':'MOBILE_APPLICATION'));}
  get filteredMetrics():RumMetric[]{
    const q=this.metricSearch.trim().toLowerCase();
    return (this.discovery?.metrics??[]).filter(m=>this.metricCompatible(m.id)&&(m.id+' '+m.name).toLowerCase().includes(q));
  }
  discover():void{
    if(this.discovering)return;
    this.discovering=true;this.discoveryError='';
    this.discoveryRequest=this.http.get<RumDiscovery>('/api/v1/rum-discovery').subscribe({
      next:d=>{this.discovery=d;this.discovering=false;this.restoreMapping();},
      error:e=>{this.discovering=false;this.discoveryError=e.status===403?'Dynatrace token needs metrics.read and entities.read.':e.status===429?'Discovery cooldown; retry shortly.':'Discovery unavailable. Check backend logs and Dynatrace connectivity.';}
    });
  }
  restoreMapping():void{
    this.applicationId='';
    try{const id=localStorage.getItem('rum.application.'+this.platform)||'';if(this.applications.some(a=>a.id===id))this.applicationId=id;}catch{}
  }
  saveMapping():void{
    try{localStorage.setItem('rum.application.'+this.platform,this.applicationId);}catch{}
  }
  constructor(private readonly http:HttpClient){}
  ngOnChanges():void{this.reset();this.descriptorRequest?.unsubscribe();this.descriptor=undefined;this.descriptorLoading=false;this.restoreMapping();if(!this.discovery)this.discover();}
  ngOnDestroy():void{this.request?.unsubscribe();this.discoveryRequest?.unsubscribe();this.descriptorRequest?.unsubscribe();}
  reset():void{this.request?.unsubscribe();this.loading=false;this.error='';this.report=undefined;}
  load():void{
    if(this.loading||!this.canScope||!this.descriptor)return;
    this.reset();this.loading=true;
    this.request=this.http.post<RumReport>('/api/v1/rum-scoped-window',{platform:this.platform,minutes:this.minutes,application:this.applicationId,metric:this.descriptor.metricId,aggregation:this.aggregation,osKey:this.platform==='WEB'?'':this.osKey,osValue:this.osValue}).subscribe({
      next:r=>{this.report=r;this.loading=false;},
      error:e=>{this.loading=false;this.error=e.status===429?'RUM cooldown: try again after 30 seconds.':e.status===503?'RUM reporting is disabled. Enable DYNATRACE_RUM_ENABLED on the server.':e.status===400?'Metric does not support this application/OS scope or aggregation.':'RUM report unavailable.';}
    });
  }
}
