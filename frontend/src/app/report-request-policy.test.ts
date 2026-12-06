import { cooldownDelayMs, reportCacheKey } from './report-request-policy';
function equal(actual:unknown,expected:unknown):void{
  if(actual!==expected)throw new Error('Expected '+expected+'; received '+actual);
}
equal(cooldownDelayMs({status:429,error:{code:'REPORT_COOLDOWN',retryAfterSeconds:8}}),8250);
equal(cooldownDelayMs({status:429,error:{code:'REPORT_RUNNING'}}),null);
equal(cooldownDelayMs({status:502,error:{code:'BIGQUERY_QUOTA_LIMIT',retryAfterSeconds:5}}),null);
equal(cooldownDelayMs({status:429,error:{code:'REPORT_COOLDOWN',retryAfterSeconds:121}}),null);
equal(cooldownDelayMs({status:429,error:{code:'REPORT_COOLDOWN',retryAfterSeconds:0}}),null);
equal(cooldownDelayMs({status:429,error:{code:'REPORT_COOLDOWN',retryAfterSeconds:'5'}}),null);
equal(cooldownDelayMs({status:429,error:'unknown'}),null);
equal(reportCacheKey('history',{a:1,b:2}),reportCacheKey('history',{b:2,a:1}));
equal(reportCacheKey('journey',{stages:['a','b']})===reportCacheKey('journey',{stages:['b','a']}),false);
equal(reportCacheKey('history',{minutes:60})===reportCacheKey('explorer',{minutes:60}),false);
