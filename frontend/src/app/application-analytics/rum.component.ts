import { CommonModule } from '@angular/common';
import { Component, Input, OnChanges, OnDestroy } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';
import { Subscription } from 'rxjs';
interface RumApp {id:string;name:string;type:string;}
interface RumMetric {id:string;name:string;unit:string;aggregations:string[];defaultAggregation?:{type:string};dimensions?:{key:string;name:string}[];}
interface RumDiscovery {applications:RumApp[];metrics:RumMetric[];generatedAtUtc:string;}
interface RumRow { selector:string;metric:string;dimensions:(string|null)[];value:number|null; }
interface RumReport {platform:string;windowStartUtc:string;windowEndUtc:string;generatedAtUtc:string;successfulSelectors:number;configuredSelectors:number;failures:string[];rows:RumRow[];}
@Component({
  selector:'app-rum',standalone:true,imports:[CommonModule,FormsModule],
  template: `
    <section class="service-panel">
      <h2>Dynatrace Real User Monitoring</h2>
      <p>RUM Classic · {{platform}} · independent of GA4. Values use the configured selector's native unit and aggregation.</p>
      <div class="discovery">
        <button type="button" (click)="discover()" [disabled]="discovering">{{discovering?'Discovering…':'Discover applications & metrics'}}</button>
        <p *ngIf="discoveryError" role="alert">{{discoveryError}}</p>
        <ng-container *ngIf="discovery as d">
          <p>{{d.applications.length}} applications · {{d.metrics.length}} metric descriptors · {{d.generatedAtUtc | date:'medium'}}</p>
          <label>Application mapping (browser preference)
            <select [(ngModel)]="applicationId" (ngModelChange)="saveMapping()"><option value="">Select application</option><option *ngFor="let a of applications" [value]="a.id">{{a.name}} ({{a.id}})</option></select>
          </label>
          <p *ngIf="platform!=='WEB'">Confirm the mobile application and OS independently; a mobile entity can contain both operating systems.</p>
          <p>Mapping is saved in this browser for reference only; it does not change the server report scope. Existing reports still use configured server selectors.</p>
          <label>Search metrics <input type="search" [(ngModel)]="metricSearch" placeholder="Crash, action, Apdex…"></label>
          <p>{{filteredMetrics.length}} matching descriptors · first 100 shown</p>
          <div class="table-scroll"><table><thead><tr><th>Metric / ID</th><th>Unit</th><th>Aggregations</th><th>Dimensions</th></tr></thead><tbody>
            <tr *ngFor="let m of filteredMetrics.slice(0,100)"><td>{{m.name}}<br><small>{{m.id}}</small></td><td>{{m.unit}}</td><td>{{(m.aggregations||[]).join(', ')}}</td><td><div *ngFor="let dim of m.dimensions || []">{{dim.key}}</div></td></tr>
          </tbody></table></div>
        </ng-container>
      </div>
      <label>Reporting window <select [(ngModel)]="minutes" (ngModelChange)="reset()" [disabled]="loading"><option *ngFor="let n of [5,15,30,60]" [ngValue]="n">{{n}} minutes</option></select></label>
      <button type="button" (click)="load()" [disabled]="loading">{{loading?'Loading…':'Load RUM report'}}</button>
      <p role="alert" *ngIf="error">{{error}}</p>
      <ng-container *ngIf="report as r">
        <p>{{r.windowStartUtc | date:'medium'}} – {{r.windowEndUtc | date:'medium'}} · generated {{r.generatedAtUtc | date:'medium'}}</p>
        <p>Successful selectors: {{r.successfulSelectors}} / {{r.configuredSelectors}} · {{r.rows.length}} series</p>
        <p role="alert" *ngIf="r.failures.length">Incomplete report: {{r.failures.join(', ')}}. Missing metrics are not zero.</p>
        <p *ngIf="!r.rows.length">No aggregate values returned.</p>
        <div class="table-scroll"><table class="service-table"><thead><tr><th>Configured selector / metric</th><th>Dimensions (source order)</th><th>Native value</th></tr></thead><tbody>
          <tr *ngFor="let row of r.rows"><td>{{row.selector}}<br><small>{{row.metric}}</small></td><td>{{row.dimensions.join(' / ') || 'All selected dimensions'}}</td><td>{{row.value===null?'Unavailable':(row.value | number:'1.0-3')}}</td></tr>
        </tbody></table></div>
      </ng-container>
      <p>Platform and application isolation depend on verified server-side selector filters. Do not compare different metric units or sum distinct counts.</p>
    </section>`,
  styles:[':host{display:block}.service-panel{padding:16px;border:1px solid var(--border);border-radius:8px}.table-scroll{overflow:auto;margin-top:12px}table{width:100%;border-collapse:collapse}td,th{text-align:left;padding:8px;border-bottom:1px solid var(--border);overflow-wrap:anywhere}button{margin-left:8px}.discovery{padding:12px 0;margin-bottom:12px;border-bottom:1px solid var(--border)}']
})
export class RumComponent implements OnChanges,OnDestroy {
  @Input() platform='WEB';
  minutes=30;loading=false;error='';report?:RumReport;
  private request?:Subscription;
  private discoveryRequest?:Subscription;
  discovery?:RumDiscovery;discovering=false;discoveryError='';applicationId='';metricSearch='';
  get applications():RumApp[]{return (this.discovery?.applications??[]).filter(a=>a.type===(this.platform==='WEB'?'APPLICATION':'MOBILE_APPLICATION'));}
  get filteredMetrics():RumMetric[]{
    const q=this.metricSearch.trim().toLowerCase();
    return (this.discovery?.metrics??[]).filter(m=>(m.id+' '+m.name).toLowerCase().includes(q));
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
  ngOnChanges():void{this.reset();this.restoreMapping();}
  ngOnDestroy():void{this.request?.unsubscribe();this.discoveryRequest?.unsubscribe();}
  reset():void{this.request?.unsubscribe();this.loading=false;this.error='';this.report=undefined;}
  load():void{
    if(this.loading)return;
    this.reset();this.loading=true;
    this.request=this.http.get<RumReport>('/api/v1/rum-window',{params:{platform:this.platform,minutes:this.minutes}}).subscribe({
      next:r=>{this.report=r;this.loading=false;},
      error:e=>{this.loading=false;this.error=e.status===429?'RUM cooldown: try again after 30 seconds.':e.status===503?'RUM disabled or selectors not configured. Check server configuration.':'RUM report unavailable.';}
    });
  }
}
