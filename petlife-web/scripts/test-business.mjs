import fs from 'node:fs'
import vm from 'node:vm'
import assert from 'node:assert/strict'
import ts from 'typescript'
import {parse,compileTemplate} from '@vue/compiler-sfc'
const source=fs.readFileSync(new URL('../src/lib/time.ts',import.meta.url),'utf8').replace(/export /g,'')
const time=vm.createContext({Date,Intl})
vm.runInContext(ts.transpileModule(`${source}\nglobalThis.time={instant,shanghaiDate,addDays,displayTime,displayDateTime}`,{compilerOptions:{target:ts.ScriptTarget.ES2020}}).outputText,time)
assert.equal(time.time.shanghaiDate(new Date('2026-10-31T16:01:00Z')),'2026-11-01')
assert.equal(time.time.addDays('2026-12-31',1),'2027-01-01')
assert.equal(time.time.instant('2026-10-24T09:30:00'),Date.parse('2026-10-24T01:30:00Z'))
assert.equal(time.time.displayTime('2026-10-24T09:30:00+08:00'),'09:30')
for(const name of ['BookingPage','OrderWorkspace','PetPage','CouponPage','MerchantSettings']){
 const file=new URL(`../src/components/${name}.vue`,import.meta.url)
 const {descriptor,errors}=parse(fs.readFileSync(file,'utf8'))
 assert.deepEqual(errors,[])
 assert.deepEqual(compileTemplate({source:descriptor.template.content,filename:name,id:'business-regression'}).errors,[])
}
// A response from an older selection must not overwrite the newest availability or quote.
const booking=fs.readFileSync(new URL('../src/components/BookingPage.vue',import.meta.url),'utf8')
const script=parse(booking).descriptor.scriptSetup.content.replace(/^import .*$/gm,'')
const waits=[],watches=[];let currentAvailability,currentQuote
const deferred=()=>{let resolve;const promise=new Promise(r=>resolve=r);return {promise,resolve}}
const ctx=vm.createContext({
 defineProps:()=>({service:{id:'service1',petSpecies:'DOG',minWeightKg:0.1,maxWeightKg:50,price:120},pets:[{id:'pet1',species:'DOG',weightKg:5}]}),
 defineEmits:()=>()=>{},ref:value=>({value}),computed:get=>({get value(){return get()}}),watch:(dependencies,fn)=>watches.push(fn),onUnmounted:()=>{},
 business:{coupons:async()=>({items:[],total:0}),availability:()=>currentAvailability.promise,quote:()=>currentQuote.promise},
 ApiError:class extends Error{},newKey:()=>String(waits.length),shanghaiDate:()=> '2026-10-24',addDays:time.time.addDays,instant:time.time.instant,Date,JSON,
})
vm.runInContext(ts.transpileModule(`${script}\nglobalThis.booking={availability,price,date,start,quote,slots,invalidate}`,{compilerOptions:{target:ts.ScriptTarget.ES2020}}).outputText,ctx)
currentAvailability=deferred();const old=currentAvailability;const first=ctx.booking.availability();ctx.booking.date.value='2026-10-25';currentAvailability=deferred();const second=ctx.booking.availability();currentAvailability.resolve({starts:[{startAt:'new'}]});await second;old.resolve({starts:[{startAt:'old'}]});await first;assert.equal(ctx.booking.slots.value[0].startAt,'new')
ctx.booking.start.value='2026-10-25T10:00:00+08:00';currentQuote=deferred();const pricing=ctx.booking.price();ctx.booking.invalidate();currentQuote.resolve({payableAmount:120});await pricing;assert.equal(ctx.booking.quote.value,null)
console.log('PASS: Beijing date/month boundaries, time offsets, component templates, stale availability rejection, and quote invalidation')
