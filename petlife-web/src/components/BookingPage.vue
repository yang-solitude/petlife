<script setup lang="ts">
import { ref, computed, watch, onUnmounted } from 'vue'
import { business } from '../lib/business-api'
import { ApiError,newKey } from '../lib/api'
import { shanghaiDate,addDays,displayTime,amount,instant } from '../lib/time'
import type { Service,Pet,Coupon,Slot,Quote,Order,Id } from '../lib/types'
const props=defineProps<{service:Service;pets:Pet[]}>()
const emit=defineEmits<{created:[Order];back:[];pets:[];unauthorized:[]}>()
const petId=ref<Id|''>(props.pets.find(p=>p.species===props.service.petSpecies)?.id||'')
const date=ref(shanghaiDate()), start=ref(''), couponId=ref<Id|''>(''), remark=ref(''), slots=ref<Slot[]>([]),coupons=ref<Coupon[]>([]),quote=ref<Quote|null>(null),busy=ref(false),error=ref(''),empty=ref('')
let generation=0,quoteGeneration=0,alive=true;let pending:{payload:string;key:string}|null=null
const pet=computed(()=>props.pets.find(p=>String(p.id)===String(petId.value)))
const eligible=computed(()=>!!pet.value&&pet.value.species===props.service.petSpecies&&Number(pet.value.weightKg)>=Number(props.service.minWeightKg)&&Number(pet.value.weightKg)<=Number(props.service.maxWeightKg))
const usableCoupons=computed(()=>coupons.value.filter(c=>c.status==='AVAILABLE'&&Number(c.thresholdAmount)<=Number(props.service.price)&&instant(c.validFrom)<=Date.now()&&instant(c.validTo)>Date.now()))
function fail(e:unknown){error.value=e instanceof Error?e.message:'请求失败，请重试';if(e instanceof ApiError&&e.status===401)emit('unauthorized')}
function invalidate(){quote.value=null;quoteGeneration++;pending=null}
async function availability(){const current=++generation;invalidate();start.value='';slots.value=[];error.value='';empty.value='';if(!eligible.value){empty.value=pet.value?'此服务不适用于该宠物的种类或体重。':'请先添加或选择宠物。';return}try{const r=await business.availability(props.service.id,petId.value,date.value);if(!alive||current!==generation)return;slots.value=r.starts;empty.value=({SHOP_PAUSED:'门店暂停新预约，请稍后再试。',SHOP_REST_DAY:'当天门店休息，请更换日期。',NO_AVAILABLE_SLOT:'当天没有连续可用名额，请更换日期。'} as Record<string,string>)[r.reason||'']||'当天没有可预约时段。'}catch(e){if(current===generation&&alive)fail(e)}}
watch([petId,date,()=>props.service.id],availability,{immediate:true})
watch([start,couponId,remark],invalidate,{flush:'sync'})
async function loadCoupons(){try{let p=1,total=0;const list:Coupon[]=[];do{const r=await business.coupons(p++);list.push(...r.items);total=Number(r.total)}while(list.length<total&&p<100);if(alive)coupons.value=list}catch(e){fail(e)}}
loadCoupons()
function request(){return {petId:petId.value,serviceId:props.service.id,startAt:start.value,userCouponId:couponId.value||null}}
async function price(){if(!start.value||!eligible.value)return;busy.value=true;const current=++quoteGeneration;try{const r=await business.quote(request());if(alive&&current===quoteGeneration)quote.value=r}catch(e){if(current===quoteGeneration)fail(e)}finally{busy.value=false}}
async function recover(key:string){try{const order=await business.creationResult(key);pending=null;if(alive)emit('created',order);return true}catch(e){if(e instanceof ApiError&&e.status===404)return false;throw e}}
async function create(){
 if(!quote.value||busy.value)return
 busy.value=true;error.value=''
 const q=quote.value,data={...request(),remark:remark.value,expectedServiceVersion:q.serviceVersion,expectedOriginalAmount:q.originalAmount,expectedDiscountAmount:q.discountAmount,expectedPayableAmount:q.payableAmount},payload=JSON.stringify(data)
 const retry=pending?.payload===payload
 if(!retry)pending={payload,key:newKey()}
 const key=pending!.key
 try{
  if(retry&&await recover(key))return
  const order=await business.create(data,key);pending=null;if(alive)emit('created',order)
 }catch(e){
  if(!alive)return
  if(e instanceof ApiError&&e.status<500){fail(e);invalidate();if(['SLOT_UNAVAILABLE','SERVICE_CHANGED','PRICE_CHANGED'].includes(e.code))await availability()}
  else{try{if(await recover(key))return}catch(lookupError){if(lookupError instanceof ApiError&&lookupError.status===401){fail(lookupError);return}}if(alive){fail(e);error.value+='。暂未确认下单结果，请保留当前选择重试；系统会先查询结果并复用原提交编号。'}}
 }finally{if(alive)busy.value=false}
}
onUnmounted(()=>{alive=false;generation++;quoteGeneration++})
</script>
<template><section class="workspace-view"><button class="back-button" @click="emit('back')">← 返回服务目录</button><div class="workspace-head"><h1>为它留一个舒服的时段。</h1><p>未来14天可约，至少提前60分钟。付款前最多保留名额15分钟。</p></div><div class="booking-layout"><aside class="booking-summary"><h2>{{service.name}}</h2><p>{{service.description}}</p><b>¥{{amount(service.price)}} / {{service.durationMinutes}} 分钟</b><p>{{service.petSpecies==='CAT'?'猫咪':'狗狗'}} · {{service.minWeightKg}}–{{service.maxWeightKg}} kg</p><label>选择宠物<select v-model="petId" :disabled="busy"><option value="">请选择</option><option v-for="p in pets" :key="p.id" :value="p.id">{{p.nickname}} · {{p.species==='CAT'?'猫':'狗'}} · {{p.weightKg}} kg</option></select></label><button class="quiet-button" @click="emit('pets')">管理宠物档案</button></aside><div class="booking-panel"><label>预约日期（北京时间）<input v-model="date" :disabled="busy" type="date" :min="shanghaiDate()" :max="addDays(shanghaiDate(),13)" /></label><div class="slots-grid"><button v-for="s in slots" :key="s.startAt" class="slot" :disabled="busy" :class="{chosen:start===s.startAt}" @click="start=s.startAt"><b>{{displayTime(s.startAt)}}–{{displayTime(s.endAt)}}</b><small>余 {{s.minRemaining}} 个名额</small></button></div><p v-if="!slots.length" class="empty-state compact">{{empty}}</p><label>优惠券<select v-model="couponId" :disabled="busy"><option value="">不使用优惠券</option><option v-for="c in usableCoupons" :key="c.id" :value="c.id">{{c.name}} · 满{{c.thresholdAmount}}减{{c.faceValue}}</option></select></label><label>护理备注<textarea v-model="remark" :disabled="busy" maxlength="500" placeholder="宠物习惯、需要注意的事项" /></label><p v-if="error" class="inline-error" role="alert">{{error}}</p><button class="outline-button" :disabled="busy||!start||!eligible" @click="price">确认服务与金额</button><div v-if="quote" class="quote-box"><div><span>原价</span><b>¥{{amount(quote.originalAmount)}}</b></div><div><span>优惠</span><b>− ¥{{amount(quote.discountAmount)}}</b></div><div class="quote-total"><span>应付</span><strong>¥{{amount(quote.payableAmount)}}</strong></div><p>已付款订单距预约至少两小时可全额取消，核销后不能普通取消。</p><button class="primary-button full" :disabled="busy" @click="create">提交预约并前往付款</button></div></div></div></section></template>
