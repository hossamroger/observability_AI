import { discoverEvents, discoverPairs, evaluatePair, compatible } from './lifecycle-discovery';
import { ExplorerRow } from '../metric.model';
const rows:ExplorerRow[]=[];
function add(name:string,keys:string[],platform:ExplorerRow['platform']='IOS'){
  rows.push({platform,kind:'EVENT',label:'v_'+name,detail:'',version:'',events:100,sessions:10,users:10});
  for(const key of keys)rows.push({platform,kind:'PARAMETER',label:'v_'+name,detail:'v_'+key,version:'',events:80,sessions:10,users:10});
}
function check(actual:unknown,expected:unknown){if(actual!==expected)throw new Error('Expected '+expected+'; got '+actual);}
add('example_click',['service_id','ga_session_id']);
add('example_payment',['transaction_id','action_result']);
add('example_start',['service_id','transaction_id','application_step']);
add('example_outcome',['service_id','transaction_id','action_result']);
add('other_platform',['service_id','transaction_id','action_result'],'WEB');
add('name_only',['service_name','transaction_id','action_result']);
const events=discoverEvents(rows,'IOS');
const get=(name:string)=>events.find(e=>e.name===name);
check(events.length,5);
check(compatible(evaluatePair(get('example_click'),get('example_payment'))),false);
check(compatible(evaluatePair(get('example_start'),get('example_outcome'))),true);
check(compatible(evaluatePair(get('example_outcome'),get('example_outcome'))),false);
check(compatible(evaluatePair(get('example_start'),get('name_only'))),false);
check(discoverPairs(events).length,1);
check(discoverPairs(events)[0].correlationKeys.join(','),'transaction_id');
check(discoverPairs(events)[0].resultKeys.join(','),'action_result');
check(get('example_start')?.parameters[0].events,80);
console.log('Lifecycle discovery policy assertions passed');
