import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Component, Input, OnChanges, OnDestroy } from '@angular/core';
import { Subscription } from 'rxjs';
import { DashboardService } from '../dashboard.service';
import { ExplorerReport, JourneyReport, JourneyRequest, Platform } from '../metric.model';

interface StageOption { value:string; label:string; }
interface JourneyTemplate { name:string; correlation:JourneyRequest['correlation']; followupMinutes:number; stages:string[]; }
const PRESETS:JourneyTemplate[]=[
  {name:'Payment · initiation to purchase (session)',correlation:'SESSION',followupMinutes:15,stages:['EVENT:payment_initiated','EVENT:purchase']},
  {name:'Payment · initiation to purchase (transaction ID)',correlation:'TRANSACTION',followupMinutes:15,stages:['EVENT:payment_initiated','EVENT:purchase']},
  {name:'Payment · initiation to failure event',correlation:'SESSION',followupMinutes:15,stages:['EVENT:payment_initiated','EVENT:payment_failed']},
  {name:'Checkout to purchase',correlation:'SESSION',followupMinutes:15,stages:['EVENT:begin_checkout','EVENT:purchase']},
  {name:'Startup to home',correlation:'SESSION',followupMinutes:5,stages:['EVENT:session_start','SCREEN:home_page']},
  {name:'Service discovery to payment',correlation:'SESSION',followupMinutes:15,stages:['EVENT:service_card_click','EVENT:payment_initiated']},
  {name:'iOS · login screen to login event',correlation:'SESSION',followupMinutes:15,stages:['CLASS:NewLoginViewController','CLASS:UAEPassWebViewController','EVENT:login']},
  {name:'Web · workflow initiation to action',correlation:'SESSION',followupMinutes:15,stages:['EVENT:application_initiate_action','EVENT:application_action']}
];

@Component({selector:'app-journey-builder',standalone:true,imports:[CommonModule,FormsModule],
  templateUrl:'./journey-builder.component.html',styleUrls:['./journey-builder.component.css']})
export class JourneyBuilderComponent implements OnChanges,OnDestroy {
  @Input() platform:Platform='WEB';
  @Input() discovery!:ExplorerReport;
  correlation:JourneyRequest['correlation']='SESSION';
  followupMinutes=5;
  stages:string[]=['',''];
  options:StageOption[]=[];
  saved:JourneyTemplate[]=[];
  name='';
  error='';
  note='';
  loading=false;
  report?:JourneyReport;
  private subscription?:Subscription;

  constructor(private readonly dashboard:DashboardService){}
  ngOnChanges():void {
    this.subscription?.unsubscribe();
    this.loading=false;this.report=undefined;this.error='';this.note='';
    const options=new Map<string,StageOption>();
    const add=(kind:string,label:string)=>{
      if(!label.startsWith('v_'))return;
      const value=kind+':'+label.slice(2);
      if(!/^(EVENT|SCREEN|CLASS):[A-Za-z_][A-Za-z0-9_.$-]{0,63}$/.test(value))return;
      options.set(value,{value,label:kind+' · '+label.slice(2)});
    };
    for(const row of this.discovery?.rows??[]){
      if(row.platform!==this.platform)continue;
      if(row.kind==='EVENT')add('EVENT',row.label);
      if(row.kind==='SCREEN'&&!row.version){add('SCREEN',row.label);add('CLASS',row.detail);}
    }
    this.options=[...options.values()].sort((a,b)=>a.label.localeCompare(b.label));
    this.stages=['',''];this.correlation='SESSION';this.followupMinutes=5;this.name='';
    this.restore();
  }
  ngOnDestroy():void {this.subscription?.unsubscribe();}
  private get storageKey():string{return 'observability.journeys.v1.'+this.platform;}
  private restore():void {
    this.saved=[];
    try{
      const parsed:unknown=JSON.parse(localStorage.getItem(this.storageKey)||'[]');
      if(Array.isArray(parsed))this.saved=parsed.filter((v):v is JourneyTemplate=>v&&typeof v.name==='string'&&
        ['SESSION','TRANSACTION'].includes(v.correlation)&&[5,15,30].includes(v.followupMinutes)&&Array.isArray(v.stages)&&
        v.stages.length>=2&&v.stages.length<=6&&v.stages.every((s:unknown)=>typeof s==='string'&&/^(EVENT|SCREEN|CLASS):[A-Za-z_][A-Za-z0-9_.$-]{0,63}$/.test(s))).slice(0,20);
    }catch{/* Unavailable browser storage. */}
  }
  private persist():void {
    try{localStorage.setItem(this.storageKey,JSON.stringify(this.saved));this.note='Saved in this browser.';}
    catch{this.note='Browser storage unavailable; saved for this session only.';}
  }
  get stageOptions():StageOption[]{return this.options.filter(o=>this.correlation==='SESSION'||o.value.startsWith('EVENT:'));}
  get presets():JourneyTemplate[]{return PRESETS.filter(p=>p.stages.every(s=>this.options.some(o=>o.value===s)));}
  applyTemplate(template:JourneyTemplate):void {
    this.correlation=template.correlation;this.followupMinutes=template.followupMinutes;this.stages=[...template.stages];this.name=template.name;this.changed();
  }
  chooseTemplate(value:string):void {
    const [kind,index]=value.split(':');const template=(kind==='preset'?this.presets:this.saved)[Number(index)];
    if(template)this.applyTemplate(template);
  }
  changed():void {this.report=undefined;this.error='';this.note='';}
  changeCorrelation(value:JourneyRequest['correlation']):void {this.correlation=value;this.changed();}
  setStage(index:number,value:string):void {this.stages=this.stages.map((s,i)=>i===index?value:s);this.changed();}
  addStage():void {if(this.stages.length<6){this.stages=[...this.stages,''];this.changed();}}
  removeStage(index:number):void {if(this.stages.length>2){this.stages=this.stages.filter((_,i)=>i!==index);this.changed();}}
  moveStage(index:number,direction:number):void {
    const next=index+direction;if(next<0||next>=this.stages.length)return;
    const copy=[...this.stages];[copy[index],copy[next]]=[copy[next],copy[index]];this.stages=copy;this.changed();
  }
  trackIndex(index:number):number{return index;}
  stageAvailable(stage:string):boolean{return this.stageOptions.some(o=>o.value===stage);}
  get validStages():boolean{return this.stages.length>=2&&this.stages.every(s=>this.stageAvailable(s));}
  get validWindow():boolean{return !!this.discovery&&(Date.parse(this.discovery.windowEndUtc)-Date.parse(this.discovery.windowStartUtc))>this.followupMinutes*60000;}
  get canRun():boolean{return this.validStages&&this.validWindow&&!this.loading;}
  save():void {
    const name=this.name.trim();
    if(!name||!this.validStages)return;
    this.saved=[...this.saved.filter(t=>t.name!==name),{name,correlation:this.correlation,followupMinutes:this.followupMinutes,stages:[...this.stages]}].slice(-20);
    this.persist();
  }
  removeSaved(index:number):void {this.saved=this.saved.filter((_,i)=>i!==index);this.persist();}
  run():void {
    if(!this.canRun)return;
    this.loading=true;this.error='';this.note='';this.report=undefined;
    this.subscription=this.dashboard.loadJourney({platform:this.platform,correlation:this.correlation,followupMinutes:this.followupMinutes,
      stages:[...this.stages],from:this.discovery.windowStartUtc,to:this.discovery.windowEndUtc}).subscribe({
      next:report=>{this.report=report;this.loading=false;},
      error:err=>{this.loading=false;this.error=err.status===429?'Another report is running or the shared reporting cooldown has not elapsed. Retry after the cooldown.'
        :err.status===400?'Invalid stages or reporting window.'
        :err.status===503?'On-demand analytics is disabled.'
        :'Journey report failed. Check export availability, query limit and reporting logs.';}
    });
  }
  percent(value:number,total:number):number|null{return total>0?100*value/total:null;}
  get firstCount():number{return this.report?.rows[0]?.reached??0;}
  get lastCount():number{const rows=this.report?.rows??[];return rows[rows.length-1]?.reached??0;}
  get groupLabel():string{return this.correlation==='SESSION'?'sessions':'transaction-ID groups';}
  seconds(ms:number|null):number|null{return ms==null?null:ms/1000;}
}
