<script setup lang="ts">
import { ref, computed, watch, onMounted, onUnmounted } from 'vue'
import { ElMessage } from 'element-plus'
import { business } from '../lib/business-api'
import { ApiError, newKey } from '../lib/api'
import { shanghaiDate, addDays, displayDateTime, displayTime, amount, statuses, instant } from '../lib/time'
import type { Order, Statistics, OrderAction } from '../lib/types'
const props=defineProps<{merchant:boolean; initialOrder?:Order|null}>()
const emit=defineEmits<{changed:[];unauthorized:[]}>()
const today=shanghaiDate()
const from=ref(today), to=ref(today), status=ref(''), keyword=ref(''), page=ref(1), total=ref(0)
const orders=ref<Order[]>([]), stats=ref<Statistics|null>(null), detail=ref<Order|null>(null), busy=ref(false), error=ref('')
const cancelOpen=ref(false), cancelReason=ref('临时有事，无法到店'), cancelNote=ref(''), checkCode=ref(''), reviewOpen=ref(false), rating=ref(5), content=ref('')
const now=ref(Date.now()), clockOffset=ref(0), reviewRows=ref<{id:string|number;orderId:string|number;rating:number;content:string;createdAt:string;visibility:string}[]>([]), reviewPage=ref(1),reviewTotal=ref(0)
let requestVersion=0, detailVersion=0, interval:number|undefined, ticker:number|undefined, running=false, alive=true, queued=false
const keys=new Map<string,{payload:string;key:string}>()
function operationKey(operation:string,payload='') { const previous=keys.get(operation); if(previous?.payload===payload)return previous.key; const key=newKey();keys.set(operation,{payload,key});return key }
function fail(e:unknown) { error.value=e instanceof Error?e.message:'请求失败，请重试'; if(e instanceof ApiError&&e.status===401)emit('unauthorized') }
const has=(o:Order,a:OrderAction)=>o.allowedActions?.includes(a)
const countdown=computed(()=> { if(!detail.value)return ''; const seconds=Math.max(0,Math.ceil((instant(detail.value.paymentDeadline)-now.value-clockOffset.value)/1000));return `${Math.floor(seconds/60)}分${String(seconds%60).padStart(2,'0')}秒` })
const daily=computed(()=>{const rows: {date:string;count:number;completed:number}[]=[]; for(let d=from.value;d<=to.value&&rows.length<90;d=addDays(d,1)){const list=stats.value?.appointments.filter(r=>String(r.date).slice(0,10)===d)||[];rows.push({date:d,count:list.reduce((n,r)=>n+Number(r.count),0),completed:list.filter(r=>r.status==='COMPLETED').reduce((n,r)=>n+Number(r.count),0)})} return rows})
async function refresh() {
  if(!alive)return
  if(running){queued=true;return}
  if(!from.value||!to.value||from.value>to.value||instant(`${addDays(to.value,1)}T00:00:00`)-instant(`${from.value}T00:00:00`)>90*86400000){error.value='请选择不超过90天的有效日期范围';return}
  running=true;const version=++requestVersion
  try {
    const p=new URLSearchParams({dateFrom:from.value,dateTo:to.value,page:String(page.value),size:'20'})
    if(status.value)p.set('status',status.value);if(keyword.value.trim())p.set('keyword',keyword.value.trim())
    const [list,report]=await Promise.all([business.orders(props.merchant,p),business.stats(props.merchant,from.value,addDays(to.value,1))])
    if(!alive||version!==requestVersion)return
    orders.value=list.items;total.value=Number(list.total);stats.value=report;error.value=''
    if(list.serverTime)clockOffset.value=instant(list.serverTime)-Date.now()
    const detailId=detail.value?.id
    if(detailId){const updated=await business.order(props.merchant,detailId);if(alive&&detail.value?.id===detailId&&version===requestVersion)detail.value=updated}
  }catch(e){if(alive)fail(e)}finally{running=false;if(queued&&alive){queued=false;void refresh()}}
}
async function apply(){page.value=1;requestVersion++;await refresh()}
async function preset(month=false){from.value=month?`${shanghaiDate().slice(0,7)}-01`:shanghaiDate();to.value=month?addDays(`${Number(from.value.slice(0,4))+(from.value.slice(5,7)==='12'?1:0)}-${String(Number(from.value.slice(5,7))%12+1).padStart(2,'0')}-01`,-1):from.value;await apply()}
async function open(order:Order){const version=++detailVersion;try{const result=await business.order(props.merchant,order.id);if(!alive||version!==detailVersion)return;detail.value=result;checkCode.value='';if(detail.value.serverTime)clockOffset.value=instant(detail.value.serverTime)-Date.now()}catch(e){if(alive&&version===detailVersion)fail(e)}}
async function act(action:string,value?:string){
  if(!detail.value||busy.value)return
  busy.value=true;error.value='';const id=detail.value.id;const op=`${action}:${id}`
  try {
    detail.value=await business.action(props.merchant,id,action,operationKey(op,value||''),value)
    keys.delete(op);cancelOpen.value=false;checkCode.value='';await refresh();emit('changed');ElMessage.success('订单已更新')
  }catch(e){
    // Read authoritative state after an uncertain response before offering a retry.
    try{detail.value=await business.order(props.merchant,id)}catch{ /* preserve original error */ }
    await refresh();fail(e)
  }finally{busy.value=false}
}
function beginCancel(){cancelReason.value=props.merchant?'门店经营安排调整':'临时有事，无法到店';cancelNote.value='';cancelOpen.value=true}
async function submitCancel(){const reason=cancelReason.value==='其他'?cancelNote.value.trim():`${cancelReason.value}${cancelNote.value.trim()?`：${cancelNote.value.trim()}`:''}`;if(!reason||reason.length>500){error.value='请填写不超过500字的取消原因';return}await act('cancel',reason)}
async function submitReview(){if(!detail.value||!content.value.trim())return;busy.value=true;try{const payload=JSON.stringify([rating.value,content.value]);await business.review(detail.value.id,rating.value,content.value.trim(),operationKey(`review:${detail.value.id}`,payload));reviewOpen.value=false;content.value='';await refresh();await loadReviews();emit('changed')}catch(e){fail(e)}finally{busy.value=false}}
async function loadReviews(){try{const r=await business.reviews(props.merchant,reviewPage.value);reviewRows.value=r.items;reviewTotal.value=Number(r.total)}catch(e){fail(e)}}
function visibility(){if(document.visibilityState==='visible')refresh()}
watch(()=>props.initialOrder,async o=>{if(o){from.value=shanghaiDate(new Date(instant(o.startAt)));to.value=from.value;page.value=1;await open(o);await refresh()}},{immediate:true})
onMounted(()=>{refresh();loadReviews();interval=window.setInterval(()=>{if(document.visibilityState==='visible'&&!busy.value)refresh()},15000);ticker=window.setInterval(()=>{now.value=Date.now()},1000);document.addEventListener('visibilitychange',visibility);window.addEventListener('focus',visibility)})
onUnmounted(()=>{alive=false;requestVersion++;window.clearInterval(interval);window.clearInterval(ticker);document.removeEventListener('visibilitychange',visibility);window.removeEventListener('focus',visibility)})
</script>

<template>
  <section class="workspace-view operations-workspace">
    <div class="workspace-head"><p class="eyebrow">{{ merchant?'门店经营':'我的预约' }}</p><h1>{{ merchant?'把每一份预约，安排妥当。':'下一次见面，已经安排好了。' }}</h1><p>所有时间均为北京时间。页面可见时每15秒更新。</p></div>
    <form class="filter-row" @submit.prevent="apply"><button type="button" class="quiet-button" @click="preset()">今日</button><button type="button" class="quiet-button" @click="preset(true)">本月</button><label>开始<input v-model="from" type="date" required /></label><label>结束<input v-model="to" type="date" required /></label><label>状态<select v-model="status"><option value="">全部</option><option v-for="(label,key) in statuses" :key="key" :value="key">{{label}}</option></select></label><label>搜索<input v-model="keyword" maxlength="100" placeholder="订单号、宠物或服务" /></label><button class="primary-button" :disabled="busy">查询</button></form>
    <p v-if="error" class="inline-error" role="alert">{{error}}</p>
    <div v-if="stats" class="report-strip"><div><small>预约数</small><b>{{stats.appointmentCount}}</b></div><div><small>新增订单</small><b>{{stats.createdOrders}}</b></div><div><small>待履约</small><b>{{stats.pendingAppointments}}</b></div><div><small>已完成</small><b>{{stats.completedOrders}}</b></div><div><small>已取消</small><b>{{stats.cancelledOrders}}</b></div><div><small>{{merchant?'收款':'付款'}}</small><b>¥{{amount(stats.payments.amount)}}</b></div><div><small>退款</small><b>¥{{amount(stats.refunds.amount)}}</b></div><div><small>{{merchant?'净收款':'净支出'}}</small><b>¥{{amount(stats.netReceipts)}}</b></div></div>
    <p class="section-note">预约按预约开始时间，新增按下单时间，完成/取消按操作时间，收款和退款按发生时间统计。汇总包含所选日期的全部数据，不受下方状态、搜索和分页影响。</p>
    <div class="record-list"><article v-for="order in orders" :key="order.id" class="order-line"><div><strong>{{displayDateTime(order.startAt)}}</strong><p>{{order.petNameSnapshot}} · {{order.serviceNameSnapshot}}</p><small>{{order.orderNo}}</small><p v-if="order.cancelReason">取消原因：{{order.cancelReason}}</p></div><span class="state-pill">{{statuses[order.status]}}</span><b>¥{{amount(order.payableAmount)}}</b><button class="outline-button" @click="open(order)">详情{{has(order,'PAY')?' / 付款':''}}</button></article><p v-if="!orders.length" class="empty-state">所选日期没有符合条件的订单。可切换日期或清除筛选。</p></div>
    <div class="pagination"><button :disabled="page===1" @click="page--;refresh()">上一页</button><span>第 {{page}} / {{Math.max(1,Math.ceil(total/20))}} 页，共 {{total}} 单</span><button :disabled="page*20>=total" @click="page++;refresh()">下一页</button></div>
    <details v-if="merchant&&stats" class="report-details"><summary>每日预约趋势与服务汇总</summary><div class="report-columns"><div><h3>每日预约 / 已完成</h3><div v-for="r in daily" :key="r.date" class="trend-row"><span>{{r.date}}</span><meter min="0" :max="Math.max(1,...daily.map(d=>d.count))" :value="r.count"/><b>{{r.count}} / {{r.completed}}</b></div></div><div><h3>按服务</h3><p v-for="r in stats.services" :key="r.name">{{r.name}}：预约 {{r.appointments}} / 完成 {{r.completed}}</p><h3>按分类</h3><p v-for="r in stats.categories" :key="r.name">{{r.name}}：预约 {{r.appointments}} / 完成 {{r.completed}}</p><p class="section-note">服务与分类均按下单快照统计，完成数为这些预约中当前已完成的数量。</p></div></div></details>
    <details class="report-details" @toggle="loadReviews"><summary>{{merchant?'顾客评价':'我的评价记录'}}</summary><p v-for="r in reviewRows" :key="r.id">{{'★'.repeat(r.rating)}} {{r.content}} <small>{{displayDateTime(r.createdAt)}} · {{r.visibility==='HIDDEN'?'已隐藏':'可见'}}</small></p><p v-if="!reviewRows.length">暂无评价记录。</p><div class="pagination"><button :disabled="reviewPage===1" @click="reviewPage--;loadReviews()">上一页</button><span>共 {{reviewTotal}} 条</span><button :disabled="reviewPage*20>=reviewTotal" @click="reviewPage++;loadReviews()">下一页</button></div></details>
    <el-dialog :model-value="!!detail" title="预约订单详情" width="min(720px, 94vw)" @close="detail=null;cancelOpen=false;reviewOpen=false">
      <template v-if="detail"><div class="detail-heading"><h2>{{detail.serviceNameSnapshot}}</h2><span class="state-pill">{{statuses[detail.status]}}</span></div><p>{{detail.orderNo}}</p><dl class="detail-grid"><dt>预约时间</dt><dd>{{displayDateTime(detail.startAt)}}—{{displayTime(detail.endAt)}}</dd><dt>宠物</dt><dd>{{detail.petNameSnapshot}}</dd><dt>门店</dt><dd>{{detail.shopNameSnapshot}} · {{detail.shopPhoneSnapshot}}<br>{{detail.shopAddressSnapshot}}</dd><dt>金额</dt><dd>原价 ¥{{amount(detail.originalAmount)}} − 优惠 ¥{{amount(detail.discountAmount)}} = 应付 ¥{{amount(detail.payableAmount)}}</dd><dt>护理备注</dt><dd>{{detail.userRemark||'无'}}</dd></dl>
      <p v-if="has(detail,'PAY')" class="payment-countdown">名额保留剩余 {{countdown}}。逾期将关闭订单并释放名额。</p><div v-if="!merchant&&detail.verificationCode" class="verification-code"><small>到店时向店长出示核销码</small><code>{{detail.verificationCode}}</code></div>
      <p v-if="detail.payment">模拟支付：{{detail.payment.paymentNo}} · ¥{{amount(detail.payment.amount)}} · {{displayDateTime(detail.payment.paidAt)}} · {{detail.payment.status==='REFUNDED'?'已退款':'已付款'}}</p><p v-if="detail.refund">模拟退款：¥{{amount(detail.refund.amount)}} · {{detail.refund.reason}} · {{displayDateTime(detail.refund.refundedAt)}}</p>
      <p>顾客已付款订单需在预约前至少两小时取消；不足两小时请联系门店。核销后不能普通取消。</p><p v-if="detail.cancelReason">取消原因：{{detail.cancelReason}}</p><p v-if="error" class="inline-error">{{error}}</p>
      <div class="action-row"><button v-if="has(detail,'PAY')" class="primary-button" :disabled="busy||countdown==='0分00秒'" @click="act('mock-payment')">支付 ¥{{amount(detail.payableAmount)}}（模拟）</button><button v-if="has(detail,'CANCEL')" class="outline-button" :disabled="busy" @click="beginCancel">取消预约</button><template v-if="has(detail,'CHECK_IN')"><input v-model="checkCode" placeholder="输入顾客核销码" /><button class="primary-button" :disabled="busy||!checkCode.trim()" @click="act('check-in',checkCode.trim())">核销到店</button></template><button v-if="has(detail,'COMPLETE')" class="primary-button" :disabled="busy" @click="act('complete')">完成服务</button><button v-if="has(detail,'REVIEW')" class="primary-button" @click="reviewOpen=true">评价本次服务</button></div>
      <form v-if="cancelOpen" class="editor-panel" @submit.prevent="submitCancel"><h3>确认取消预约</h3><p>预计退款 ¥{{amount(detail.paymentStatus==='PAID'?detail.payableAmount:0)}}。{{detail.couponNameSnapshot?(detail.couponValidToSnapshot&&instant(detail.couponValidToSnapshot)<=now+clockOffset?'优惠券已过期，退回后为过期状态。':'优惠券将退回，退款时已过期的券会标记过期。'):'本单未使用优惠券。'}}</p><label>原因<select v-model="cancelReason"><option>{{merchant?'门店经营安排调整':'临时有事，无法到店'}}</option><option>宠物身体不适</option><option>预约时间不合适</option><option>其他</option></select></label><label>说明<textarea v-model="cancelNote" maxlength="450" :required="cancelReason==='其他'" /></label><button class="primary-button" :disabled="busy">确认取消并按规则退款</button><button type="button" class="quiet-button" @click="cancelOpen=false">返回</button></form>
      <form v-if="reviewOpen" class="editor-panel" @submit.prevent="submitReview"><label>评分<select v-model="rating"><option v-for="n in 5" :key="n" :value="n">{{n}} 星</option></select></label><label>评价<textarea v-model="content" required maxlength="1000" /></label><button class="primary-button" :disabled="busy">提交评价</button></form>
      <h3>订单时间线</h3><ol class="order-timeline"><li v-for="(log,index) in detail.statusLog" :key="index"><b>{{statuses[log.toStatus]}}</b> · {{log.actorRole==='MERCHANT'?'店长':log.actorRole==='USER'?'顾客':'系统'}} · {{displayDateTime(log.createdAt)}}<p>{{log.reason}}</p></li></ol></template>
    </el-dialog>
  </section>
</template>
