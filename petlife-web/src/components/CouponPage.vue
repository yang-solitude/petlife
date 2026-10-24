<script setup lang="ts">
import {ref,onMounted} from 'vue'
import {business} from '../lib/business-api'
import {ApiError,newKey} from '../lib/api'
import {amount,displayDateTime} from '../lib/time'
import type {Coupon,Id} from '../lib/types'
const emit=defineEmits<{changed:[];unauthorized:[]}>()
const mine=ref<Coupon[]>([]),templates=ref<Awaited<ReturnType<typeof business.templates>>['items']>([]),error=ref(''),busy=ref(false),keys=new Map<Id,string>()
function fail(e:unknown){error.value=e instanceof Error?e.message:'操作失败';if(e instanceof ApiError&&e.status===401)emit('unauthorized')}
async function load(){try{const all:Coupon[]=[];let page=1,total=0;do{const r=await business.coupons(page++);all.push(...r.items);total=Number(r.total)}while(all.length<total&&page<100);mine.value=all;templates.value=(await business.templates()).items}catch(e){fail(e)}}
async function claim(id:Id){busy.value=true;try{if(!keys.has(id))keys.set(id,newKey());await business.claim(id,keys.get(id)!);await load();emit('changed')}catch(e){fail(e)}finally{busy.value=false}}
onMounted(load)
</script>
<template><section class="workspace-view"><div class="workspace-head"><h1>让下一次护理，更轻松一点。</h1><p>每单最多使用一张满减券，报价时确认实际优惠。</p></div><p v-if="error" class="inline-error">{{error}}</p><h2>可领取优惠券</h2><div class="coupon-grid"><article v-for="c in templates" :key="c.id" class="coupon-card"><h3>{{c.name}}</h3><b>¥{{amount(c.faceValue)}}</b><p>满 ¥{{amount(c.thresholdAmount)}} 可用 · 剩余 {{c.totalStock-c.issuedCount}} 张</p><button class="outline-button" :disabled="busy||mine.some(m=>String(m.templateId)===String(c.id))||c.issuedCount>=c.totalStock" @click="claim(c.id)">{{mine.some(m=>String(m.templateId)===String(c.id))?'已领取':'领取'}}</button></article><p v-if="!templates.length">暂无可领取的优惠券。</p></div><h2>我的优惠券</h2><div class="coupon-grid"><article v-for="c in mine" :key="c.id" class="coupon-card"><h3>{{c.name}}</h3><b>满{{c.thresholdAmount}}减{{c.faceValue}}</b><p>{{({AVAILABLE:'可用',LOCKED:'订单占用中',USED:'已使用',EXPIRED:'已过期'} as Record<string,string>)[c.status]}}</p><small>{{displayDateTime(c.validFrom)}} 至 {{displayDateTime(c.validTo)}}</small></article><p v-if="!mine.length">还没有优惠券，可以先领取上方优惠。</p></div></section></template>
