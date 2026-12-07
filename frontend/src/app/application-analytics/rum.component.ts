import { CommonModule } from '@angular/common';
import { Component, Input, OnChanges, OnDestroy } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';
import { Subscription } from 'rxjs';
interface RumRow { selector:string;metric:string;dimensions:(string|null)[];value:number|null; }
interface RumReport {platform:string;windowStartUtc:string;windowEndUtc:string;generatedAtUtc:string;successfulSelectors:number;configuredSelectors:number;failures:string[];rows:RumRow[];}
@Component({
  selector:'app-rum',standalone:true,imports:[CommonModule,FormsModule],
  template: `
    <section class="service-panel">
      <h2>Dynatrace Real User Monitoring</h2>
      <p>RUM Classic · {{platform}} · independent of GA4. Values use the configured selector's native unit and aggregation.</p>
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
  styles:[':host{display:block}.service-panel{padding:16px;border:1px solid var(--border);border-radius:8px}.table-scroll{overflow:auto;margin-top:12px}table{width:100%;border-collapse:collapse}td,th{text-align:left;padding:8px;border-bottom:1px solid var(--border);overflow-wrap:anywhere}button{margin-left:8px}']
})
export class RumComponent implements OnChanges,OnDestroy {
  @Input() platform='WEB';
  minutes=30;loading=false;error='';report?:RumReport;
  private request?:Subscription;
  constructor(private readonly http:HttpClient){}
  ngOnChanges():void{this.reset();}
  ngOnDestroy():void{this.request?.unsubscribe();}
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
