import { ServiceUsageReport } from '../metric.model';

export const SERVICE_PLATFORMS=['WEB','ANDROID','IOS'] as const;
export type ServicePlatform=typeof SERVICE_PLATFORMS[number];
export interface ServiceAlias {
  platform:ServicePlatform; event:string; parameter:string; identifier:string;
  serviceCode:string; serviceName:string;
}
const HEADER=['platform','event','parameter','identifier','service_code','service_name'];
export const CATALOG_TEMPLATE=HEADER.join(',')+'\n';

function csvRow(line:string):string[]{
  const result:string[]=[];
  let i=0;
  while(true){
    let field='';
    if(line[i]==='"'){
      i++;let closed=false;
      while(i<line.length){
        if(line[i]==='"'){
          if(line[i+1]==='"'){field+='"';i+=2;}
          else {i++;closed=true;break;}
        }else field+=line[i++];
      }
      if(!closed||(i<line.length&&line[i]!==','))throw new Error('Invalid quoted CSV field.');
    }else{
      while(i<line.length&&line[i]!==','){
        if(line[i]==='"')throw new Error('Unexpected quote in CSV field.');
        field+=line[i++];
      }
    }
    result.push(field.trim());
    if(i===line.length)return result;
    i++;
  }
}
function aliasKey(platform:string,event:string,parameter:string,identifier:string):string{
  return [platform,event,parameter,identifier].join('|');
}
export function parseCatalog(csv:string):ServiceAlias[]{
  if(csv.length>1000000)throw new Error('Catalog exceeds the 1 MB character limit.');
  const lines=csv.replace(/^\uFEFF/,'').split(/\r?\n/).filter(line=>line.trim());
  if(!lines.length||csvRow(lines[0]).join(',')!==HEADER.join(','))throw new Error('Invalid CSV header. Use the catalog template.');
  if(lines.length<2||lines.length>5001)throw new Error('Provide 1 to 5,000 mapping rows.');
  const aliases=new Set<string>(),names=new Map<string,string>(),result:ServiceAlias[]=[];
  for(let i=1;i<lines.length;i++){
    const row=csvRow(lines[i]);
    const [platform,event,parameter,identifier,serviceCode,serviceName]=row;
    if(row.length!==6||!SERVICE_PLATFORMS.includes(platform as ServicePlatform)
      ||!/^[A-Za-z_][A-Za-z0-9_]{0,63}$/.test(event)
      ||!/^(service|workflow|process|bpmn|application)[A-Za-z0-9_]{0,55}$/i.test(parameter)
      ||!(/^[A-Z]{2,8}-[0-9]{2,6}$/.test(identifier)||(/^service_?id$/i.test(parameter)&&/^[0-9]{1,12}$/.test(identifier)))
      ||!/^[A-Z]{2,8}-[0-9]{2,6}$/.test(serviceCode)||!serviceName||serviceName.length>250||/[\u0000-\u001f\u007f]/.test(serviceName))
      throw new Error('Invalid mapping at data row '+i+'.');
    const key=aliasKey(platform,event,parameter,identifier);
    if(aliases.has(key))throw new Error('Duplicate identifier mapping at data row '+i+'.');
    if(names.has(serviceCode)&&names.get(serviceCode)!==serviceName)throw new Error('Conflicting service names at data row '+i+'.');
    aliases.add(key);names.set(serviceCode,serviceName);
    result.push({platform:platform as ServicePlatform,event,parameter,identifier,serviceCode,serviceName});
  }
  return result;
}
export function aliasIndex(catalog:ServiceAlias[]):Map<string,ServiceAlias>{
  return new Map(catalog.map(a=>[aliasKey(a.platform,a.event,a.parameter,a.identifier),a]));
}
export function findAlias(index:Map<string,ServiceAlias>,report:ServiceUsageReport,id:string):ServiceAlias|undefined{
  return index.get(aliasKey(report.platform,report.event,report.key,id));
}
export function sameWindow(report:ServiceUsageReport,window:{windowStartUtc:string;windowEndUtc:string}):boolean{
  const start=Date.parse(window.windowStartUtc),end=Date.parse(window.windowEndUtc);
  return Number.isFinite(start)&&Number.isFinite(end)&&start<end&&Date.parse(report.windowStartUtc)===start&&Date.parse(report.windowEndUtc)===end;
}
export interface ComparisonRow {code:string;name:string;counts:Record<ServicePlatform,number|null>;}
export function compareReports(catalog:ServiceAlias[],reports:Partial<Record<ServicePlatform,ServiceUsageReport>>,window:{windowStartUtc:string;windowEndUtc:string}){
  const index=aliasIndex(catalog),rows=new Map<string,ComparisonRow>();
  const coverage:Partial<Record<ServicePlatform,{mapped:number;unmapped:number;unsupported:number;total:number;unmappedIds:number}>>={};
  for(const platform of SERVICE_PLATFORMS){
    const report=reports[platform];
    if(!report||report.platform!==platform||!sameWindow(report,window))continue;
    const applicable=catalog.filter(a=>a.platform===platform&&a.event===report.event&&a.parameter===report.key);
    for(const alias of applicable){
      let row=rows.get(alias.serviceCode);
      if(!row){row={code:alias.serviceCode,name:alias.serviceName,counts:{WEB:null,ANDROID:null,IOS:null}};rows.set(alias.serviceCode,row);}
      row.counts[platform]=0;
    }
    let mapped=0,unmapped=0,unmappedIds=0;
    for(const observed of report.rows.filter(r=>r.kind==='SERVICE')){
      const alias=findAlias(index,report,observed.label);
      if(!alias){unmapped+=observed.events;unmappedIds++;continue;}
      mapped+=observed.events;
      const row=rows.get(alias.serviceCode)!;
      row.counts[platform]=(row.counts[platform]??0)+observed.events;
    }
    const total=report.rows.find(r=>r.kind==='TOTAL')?.events??0;
    coverage[platform]={mapped,unmapped,unsupported:total-mapped-unmapped,total,unmappedIds};
  }
  return {rows:[...rows.values()].sort((a,b)=>a.code.localeCompare(b.code)),coverage};
}
