import { aliasIndex, CATALOG_TEMPLATE, compareReports, findAlias, parseCatalog, sameWindow } from './service-catalog';
import { ServiceUsageReport } from '../metric.model';

function equal(actual:unknown,expected:unknown):void{
  if(actual!==expected)throw new Error('Expected '+String(expected)+' received '+String(actual));
}
function rejects(action:()=>unknown):void{
  let failed=false;try{action();}catch{failed=true;}if(!failed)throw new Error('Expected validation failure');
}
const csv=CATALOG_TEMPLATE+
  'IOS,example_click,service_id,001,XX-001,"Service, example"\n'+
  'IOS,example_click,service_id,2,XX-001,"Service, example"\n'+
  'ANDROID,example_click,service_id,XX-001,XX-001,"Service, example"\n'+
  'WEB,example_click,service_code,XX-002,XX-002,Other service\n'+
  'ANDROID,example_click,service_id,XX-003,XX-003,Third service\n';
const catalog=parseCatalog(csv);
equal(catalog.length,5);equal(catalog[0].identifier,'001');equal(catalog[0].serviceName,'Service, example');
rejects(()=>parseCatalog(csv+'IOS,example_click,service_id,001,XX-002,Other service\n'));
rejects(()=>parseCatalog(csv+'IOS,example_click,service_id,4,XX-001,Conflicting name\n'));
rejects(()=>parseCatalog(CATALOG_TEMPLATE+'IOS,example_click,application_id,123,XX-001,Example\n'));
rejects(()=>parseCatalog(CATALOG_TEMPLATE+'IOS,example_click,service_id,person@example.test,XX-001,Example\n'));
rejects(()=>parseCatalog(CATALOG_TEMPLATE+'IOS,example_click,service_id,123,XX-001,"Unclosed\n'));
const window={windowStartUtc:'2026-01-01T00:00:00Z',windowEndUtc:'2026-01-01T01:00:00Z'};
const make=(platform:ServiceUsageReport['platform'],key:string,counts:[string,number][],total:number):ServiceUsageReport=>({
  ...window,platform,event:'example_click',key,generatedAtUtc:window.windowEndUtc,
  rows:[{kind:'TOTAL',label:'ALL',events:total,sessions:0,users:0},...counts.map(([label,events])=>({kind:'SERVICE' as const,label,events,sessions:0,users:0}))]
});
const ios=make('IOS','service_id',[['001',10],['2',7],['1',5]],25);
const android=make('ANDROID','service_id',[['XX-001',9]],9);
equal(findAlias(aliasIndex(catalog),ios,'001')?.serviceCode,'XX-001');
equal(findAlias(aliasIndex(catalog),ios,'1'),undefined);
equal(findAlias(aliasIndex(catalog),{...ios,event:'other_click'},'001'),undefined);
const comparison=compareReports(catalog,{IOS:ios,ANDROID:android},window);
equal(comparison.rows[0].counts.IOS,17);equal(comparison.rows[0].counts.ANDROID,9);equal(comparison.rows[0].counts.WEB,null);
equal(comparison.rows.find(r=>r.code==='XX-003')?.counts.ANDROID,0);
equal(comparison.rows.find(r=>r.code==='XX-003')?.counts.IOS,null);
equal(comparison.coverage.IOS?.unmapped,5);equal(comparison.coverage.IOS?.unsupported,3);
equal(sameWindow({...ios,windowStartUtc:'2026-01-01T00:00:00.000Z'},window),true);
equal(compareReports(catalog,{IOS:{...ios,windowEndUtc:'2026-01-01T02:00:00Z'}},window).rows.length,0);
console.log('Service catalog policy assertions passed');
