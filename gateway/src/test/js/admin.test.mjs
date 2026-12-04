import test from 'node:test';
import assert from 'node:assert/strict';
import { acceptToken, getToken, clearSession } from '../../main/resources/static/admin/js/auth/session.js';
import { request } from '../../main/resources/static/admin/js/api/client.js';
import { creditBody } from '../../main/resources/static/admin/js/utils/validation.js';
const token=(kind='admin',exp=Math.floor(Date.now()/1000)+600)=>['e30',Buffer.from(JSON.stringify({sub:'test-id',principal_type:kind,names:'Prueba',permissions:['admins.read'],exp})).toString('base64url'),'signature'].join('.');
test('session is memory-only and rejects a normal user',()=>{
 clearSession();assert.throws(()=>acceptToken(token('user')));assert.equal(getToken(),null);
 acceptToken(token());assert.ok(getToken());clearSession();assert.equal(getToken(),null);
 assert.throws(()=>acceptToken(token('admin',1)));
});
test('403 keeps session and 401 clears it',async()=>{
 acceptToken(token());globalThis.fetch=async()=>new Response('{"detail":"denied"}',{status:403});
 await assert.rejects(request('/api/user/admins/users'),e=>e.status===403);assert.ok(getToken());
 globalThis.fetch=async()=>new Response('{}',{status:401});
 await assert.rejects(request('/api/user/admins/users'),e=>e.status===401);assert.equal(getToken(),null);
});
test('credit preserves all four decimals without floating point rounding',()=>{
 assert.equal(creditBody('999999999999999.9999'),'{"amount":999999999999999.9999}');
 assert.equal(creditBody('0.0001'),'{"amount":0.0001}');
 for(const amount of ['0','-1','1.00001','1e3','1,2','1000000000000000'])assert.throws(()=>creditBody(amount));
});
test('network failure never retries an uncertain write',async()=>{
 acceptToken(token());let calls=0;globalThis.fetch=async()=>{calls++;throw new TypeError('network');};
 await assert.rejects(request('/api/account/admin/products/id/credit',{method:'POST',body:'{"amount":1}'}),e=>e.uncertain===true);
 assert.equal(calls,1);clearSession();
});
test('financial response literals keep precision for presentation',async()=>{
 acceptToken(token());globalThis.fetch=async()=>new Response('{"balance":999999999999999.9999,"alias":"Cuenta","amount":0.0001}');
 const data=await request('/api/account/admin/users/id/account');assert.equal(data.balance,'999999999999999.9999');assert.equal(data.amount,'0.0001');clearSession();
});
test('a late 401 cannot clear a newer login',async()=>{
 acceptToken(token());let complete;globalThis.fetch=()=>new Promise(resolve=>{complete=resolve;});
 const pending=request('/api/user/admins/users');
 const newer=token('admin',Math.floor(Date.now()/1000)+900);acceptToken(newer);
 complete(new Response('{}',{status:401}));await assert.rejects(pending,e=>e.status===401);
 assert.equal(getToken(),newer);clearSession();
});
