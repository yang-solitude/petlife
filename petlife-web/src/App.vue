<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { api, ApiError, newKey } from './lib/api'

type User = { id?: string; nickname?: string; username?: string; role?: 'USER' | 'MERCHANT' }
const token = ref(localStorage.getItem('petlife_token') || '')
const user = ref<User | null>(null)
const page = ref(token.value ? 'home' : 'home')
const busy = ref(false)
const error = ref('')
const shop = ref<any>({ name: '宠友生活', description: '把每一次护理，变成宠物愿意记住的好事。' })
const services = ref<any[]>([])
const pets = ref<any[]>([])
const orders = ref<any[]>([])
const coupons = ref<any[]>([])
const merchantOrders = ref<any[]>([])
const merchantServices = ref<any[]>([])
const stats = ref<any>({})
const selectedService = ref<any>(null)
const selectedPet = ref<any>(null)
const selectedDate = ref(new Date(Date.now() + 86400000 * 2).toISOString().slice(0, 10))
const starts = ref<any[]>([])
const selectedStart = ref<any>(null)
const quote = ref<any>(null)
const loginOpen = ref(!token.value)
const registerMode = ref(false)
const credentials = ref({ username: '', password: '', nickname: '' })
const petDraft = ref({ nickname: '', species: 'DOG', breed: '', sex: 'UNKNOWN', weightKg: 5, notes: '' })
const statusText = ref('正在连接门店…')
let lastErrorAt = 0

const isMerchant = computed(() => user.value?.role === 'MERCHANT')
const firstName = computed(() => user.value?.nickname || user.value?.username || '朋友')
const orderCount = computed(() => orders.value.length)

function flash(message: string) { ElMessage({ message, type: 'success' }) }
function fail(err: unknown) {
  error.value = err instanceof ApiError ? err.message : '暂时无法连接服务，请检查后端是否已启动。'
  const now = Date.now()
  if (now - lastErrorAt > 1600) {
    ElMessage({ message: error.value, type: 'error' })
    lastErrorAt = now
  }
}
function money(value: any) { return Number(value || 0).toFixed(2) }
function dateLabel(value: string) { return new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric', weekday: 'short' }).format(new Date(`${value}T12:00:00`)) }
function timeLabel(value: string) { return value ? new Date(value).toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit' }) : '' }
function statusLabel(value: string) { return ({ PENDING_PAYMENT: '待付款', PENDING_SERVICE: '待到店', IN_SERVICE: '服务中', COMPLETED: '已完成', CANCELLED: '已取消', CLOSED: '已关闭', NO_SHOW: '爽约' } as Record<string, string>)[value] || value }
function scrollServices() { document.getElementById('services')?.scrollIntoView({ behavior: 'smooth' }) }

async function loadPublic() {
  busy.value = true
  try {
    const [shopResult, servicesResult] = await Promise.allSettled([api.shop(), api.services('?page=1&size=30')])
    if (shopResult.status === 'fulfilled') {
      shop.value = shopResult.value
      statusText.value = shopResult.value.operationStatus === 'PAUSED' ? '今日暂停接单，已预约服务照常进行' : '今日营业，预约时段实时更新'
    } else {
      statusText.value = '后端未启动，当前显示门店界面'
      fail(shopResult.reason)
    }
    if (servicesResult.status === 'fulfilled') services.value = servicesResult.value.items || []
    else fail(servicesResult.reason)
  } finally { busy.value = false }
}
async function loadPrivate() {
  if (!token.value) return
  try {
    const [profile, petData, orderData, couponData] = await Promise.all([api.profile(), api.pets(), api.orders(), api.coupons()])
    user.value = profile
    pets.value = petData || []
    orders.value = orderData.items || []
    coupons.value = couponData.items || []
  } catch (e) { fail(e) }
}
async function loadMerchant() {
  try {
    const [orderData, serviceData, statsData] = await Promise.all([api.merchantOrders(), api.merchantServices(), api.merchantStats()])
    merchantOrders.value = orderData.items || []
    merchantServices.value = serviceData.items || []
    stats.value = statsData || {}
  } catch (e) { fail(e) }
}
async function submitAuth() {
  busy.value = true
  try {
    const result = registerMode.value ? await api.register(credentials.value.username, credentials.value.password, credentials.value.nickname) : await api.login(credentials.value.username, credentials.value.password)
    if (registerMode.value) { registerMode.value = false; flash('账号已创建，请登录'); return }
    token.value = result.accessToken
    localStorage.setItem('petlife_token', token.value)
    loginOpen.value = false
    await loadPrivate()
    flash('欢迎回来，今天也照顾好你的朋友')
  } catch (e) { fail(e) } finally { busy.value = false }
}
function logout() { localStorage.removeItem('petlife_token'); token.value = ''; user.value = null; page.value = 'home'; loginOpen.value = true }
async function startBooking(service: any) {
  selectedService.value = service
  if (!token.value) { loginOpen.value = true; return }
  await loadPrivate()
  selectedPet.value = pets.value[0] || null
  page.value = 'book'
  await refreshAvailability()
}
function openPrivate(target: string) {
  if (!token.value) { loginOpen.value = true; return }
  page.value = target
}
async function refreshAvailability() {
  if (!selectedService.value || !selectedPet.value) return
  busy.value = true
  try { const result = await api.availability(String(selectedService.value.id), String(selectedPet.value.id), selectedDate.value); starts.value = result.starts || []; selectedStart.value = null } catch (e) { fail(e) } finally { busy.value = false }
}
async function getQuote() {
  if (!selectedStart.value || !selectedPet.value || !selectedService.value) return
  busy.value = true
  try { quote.value = await api.quote({ petId: selectedPet.value.id, serviceId: selectedService.value.id, startAt: selectedStart.value.startAt }); } catch (e) { fail(e) } finally { busy.value = false }
}
async function placeOrder() {
  if (!quote.value || !selectedStart.value) return
  busy.value = true
  try {
    const order = await api.createOrder({ petId: selectedPet.value.id, serviceId: selectedService.value.id, startAt: selectedStart.value.startAt, expectedServiceVersion: quote.value.serviceVersion, expectedOriginalAmount: quote.value.originalAmount, expectedDiscountAmount: quote.value.discountAmount, expectedPayableAmount: quote.value.payableAmount }, newKey())
    orders.value.unshift(order)
    page.value = 'orders'
    flash('预约已保留 15 分钟，请完成支付')
    quote.value = null
  } catch (e) { fail(e) } finally { busy.value = false }
}
async function pay(order: any) { busy.value = true; try { const result = await api.pay(String(order.id || order.orderId), newKey()); Object.assign(order, result); flash('模拟支付成功，预约已确认') } catch (e) { fail(e) } finally { busy.value = false } }
async function cancel(order: any) { busy.value = true; try { const result = await api.cancel(String(order.id || order.orderId), '用户在前端取消预约', newKey()); Object.assign(order, result); flash('预约已取消') } catch (e) { fail(e) } finally { busy.value = false } }
async function createPet() { busy.value = true; try { const result = await api.createPet(petDraft.value); pets.value.push(result); petDraft.value = { nickname: '', species: 'DOG', breed: '', sex: 'UNKNOWN', weightKg: 5, notes: '' }; flash('宠物档案已保存') } catch (e) { fail(e) } finally { busy.value = false } }
async function merchantAction(order: any, action: 'checkin' | 'complete' | 'cancel') {
  busy.value = true
  try {
    const id = String(order.id || order.orderId)
    const result = action === 'checkin' ? await api.checkIn(id, window.prompt('请输入顾客核销码') || '', newKey()) : action === 'complete' ? await api.complete(id, newKey()) : await api.merchantCancel(id, '门店经营安排调整', newKey())
    Object.assign(order, result); flash(action === 'checkin' ? '已核销到店' : action === 'complete' ? '服务已完成' : '订单已取消')
  } catch (e) { fail(e) } finally { busy.value = false }
}

onMounted(async () => { await loadPublic(); await loadPrivate(); if (isMerchant.value) await loadMerchant() })
</script>

<template>
  <div class="app-shell">
    <header class="topbar">
      <button class="brand" @click="page = 'home'" aria-label="返回首页"><span class="brand-mark">友</span><span><b>宠友生活</b><small>一间认真照顾宠物的店</small></span></button>
      <div class="top-status"><span class="status-dot" :class="{ live: !busy }"></span>{{ statusText }}</div>
      <div class="top-actions"><button v-if="token" class="user-chip" @click="page = isMerchant ? 'merchant' : 'profile'"><span class="avatar">{{ firstName.slice(0, 1) }}</span>{{ firstName }}</button><button v-else class="text-button" @click="loginOpen = true">登录 / 注册</button></div>
    </header>

    <main class="page-wrap">
      <section v-if="page === 'home'" class="home-view">
        <div class="hero-grid">
          <div class="hero-copy"><p class="eyebrow">今天，给它一点被认真对待的时间</p><h1>让每一次护理，<br><em>都被好好记住。</em></h1><p class="hero-note">{{ shop.description || '从洗护、美容到到店照料，我们把时间、名额和宠物的习惯都安排妥当。' }}</p><div class="hero-actions"><button class="primary-button" @click="scrollServices">挑一个护理时段</button><button class="quiet-button" @click="page = 'orders'">查看我的预约 <span>({{ orderCount }})</span></button></div></div>
          <div class="care-card"><div class="care-card-top"><span>今日护理卡</span><span class="card-date">{{ new Date().toLocaleDateString('zh-CN', { month: 'long', day: 'numeric' }) }}</span></div><div class="pet-portrait">🐶</div><div class="care-card-name">让它舒服地回家</div><div class="care-card-line"><span>门店</span><b>{{ shop.name }}</b></div><div class="care-card-line"><span>状态</span><b class="mint-text">{{ shop.operationStatus === 'PAUSED' ? '暂停新预约' : '正在接待' }}</b></div><div class="card-stamp">PET<br>CARE</div></div>
        </div>
        <div class="quiet-ribbon"><span>店里现在有 {{ services.length }} 项护理服务</span><span>｜</span><span>提前 60 分钟预约，给彼此留一点余地</span></div>
        <section id="services" class="services-section"><div class="section-heading"><div><p class="eyebrow">把时间留给它</p><h2>今天想让谁变得更舒服？</h2></div><span class="section-note">每项服务都会显示真实时长与可约名额</span></div><div v-if="!services.length && !busy" class="empty-state">还没有可预约的服务，稍后再来看看。</div><div class="service-list"><article v-for="service in services" :key="service.id" class="service-row"><div class="service-icon" :class="service.petSpecies === 'CAT' ? 'cat' : 'dog'">{{ service.petSpecies === 'CAT' ? '🐈' : '🐕' }}</div><div class="service-main"><h3>{{ service.name }}</h3><p>{{ service.description || '温柔、耐心，按宠物状态完成每一步。' }}</p><div class="service-meta"><span>{{ service.durationMinutes }} 分钟</span><span>{{ service.petSpecies === 'CAT' ? '猫咪适用' : '狗狗适用' }}</span><span>{{ service.minWeightKg }}–{{ service.maxWeightKg }} kg</span></div></div><div class="service-price"><strong>¥{{ money(service.price) }}</strong><button class="outline-button" @click="startBooking(service)">预约</button></div></article></div></section>
        <section class="story-strip"><div><span class="story-mark">✦</span><h2>熟悉的店，熟悉的手。</h2></div><p>每次服务都会留下清晰的预约记录。你知道它什么时候来、做了什么，也知道下一次该怎么照顾。</p><button class="quiet-button" @click="page = 'profile'">管理宠物档案</button></section>
      </section>

      <section v-else-if="page === 'book'" class="workspace-view"><div class="workspace-head"><button class="back-button" @click="page = 'home'">← 返回服务</button><p class="eyebrow">预约护理</p><h1>为 {{ selectedPet?.nickname || '它' }} 留一个舒服的时段。</h1></div><div class="booking-layout"><aside class="booking-summary"><div class="summary-icon">{{ selectedService?.petSpecies === 'CAT' ? '🐈' : '🐕' }}</div><h2>{{ selectedService?.name }}</h2><p>{{ selectedService?.durationMinutes }} 分钟 · ¥{{ money(selectedService?.price) }}</p><label>选择宠物</label><select v-model="selectedPet" @change="refreshAvailability"><option v-for="pet in pets" :key="pet.id" :value="pet">{{ pet.nickname }} · {{ pet.breed || pet.species }}</option></select><button class="quiet-button small" @click="page = 'profile'">去添加宠物</button></aside><div class="booking-panel"><div class="date-picker-line"><label>选择日期</label><input v-model="selectedDate" type="date" :min="new Date().toISOString().slice(0,10)" @change="refreshAvailability" /></div><div class="slot-heading"><h2>可预约时段</h2><span>{{ dateLabel(selectedDate) }}</span></div><div class="slots-grid"><button v-for="slot in starts" :key="slot.startAt" class="slot" :class="{ chosen: selectedStart?.startAt === slot.startAt }" @click="selectedStart = slot"><b>{{ timeLabel(slot.startAt) }}</b><small>余 {{ slot.minRemaining }} 个名额</small></button></div><div v-if="!starts.length" class="empty-state compact">这一天暂时没有可用时段，换个日期试试。</div><div v-if="selectedStart" class="booking-next"><div><span>{{ dateLabel(selectedDate) }} {{ timeLabel(selectedStart.startAt) }}</span><b>{{ selectedPet?.nickname }} · {{ selectedService?.name }}</b></div><button class="primary-button" :disabled="busy" @click="getQuote">查看确认金额</button></div><div v-if="quote" class="quote-box"><div><span>服务原价</span><b>¥{{ money(quote.originalAmount) }}</b></div><div><span>优惠</span><b class="mint-text">- ¥{{ money(quote.discountAmount) }}</b></div><div class="quote-total"><span>应付</span><strong>¥{{ money(quote.payableAmount) }}</strong></div><button class="primary-button full" :disabled="busy" @click="placeOrder">确认预约并锁定名额</button></div></div></div></section>

      <section v-else-if="page === 'orders'" class="workspace-view"><div class="workspace-head"><p class="eyebrow">我的护理记录</p><h1>每一次到店，都有迹可循。</h1><p>预约、支付和服务进度都放在这里。</p></div><div class="record-list"><article v-for="order in orders" :key="order.id" class="record-row"><div class="record-date"><b>{{ new Date(order.startAt).getDate() }}</b><span>{{ new Date(order.startAt).toLocaleDateString('zh-CN', { month: 'short' }) }}</span></div><div class="record-content"><div><h3>{{ order.serviceNameSnapshot || '宠物护理服务' }}</h3><p>{{ order.petNameSnapshot || '宠物' }} · {{ timeLabel(order.startAt) }}–{{ timeLabel(order.endAt) }}</p></div><span class="state-pill" :class="String(order.status || '').toLowerCase()">{{ statusLabel(order.status) }}</span><div class="record-amount">¥{{ money(order.payableAmount) }}</div><div class="record-actions"><button v-if="order.status === 'PENDING_PAYMENT'" class="primary-button mini" @click="pay(order)">模拟支付</button><button v-if="['PENDING_PAYMENT','PENDING_SERVICE'].includes(order.status)" class="quiet-button mini" @click="cancel(order)">取消预约</button></div></div></article><div v-if="!orders.length" class="empty-state">还没有预约。去挑一项护理服务吧。</div></div></section>

      <section v-else-if="page === 'profile'" class="workspace-view"><div class="workspace-head"><p class="eyebrow">宠物档案</p><h1>先认识它，再照顾它。</h1><p>预约时会根据宠物的种类与体重筛选合适的服务。</p></div><div class="profile-grid"><div class="pet-cards"><article v-for="pet in pets" :key="pet.id" class="pet-card"><div class="pet-card-avatar">{{ pet.species === 'CAT' ? '🐈' : '🐕' }}</div><div><h3>{{ pet.nickname }}</h3><p>{{ pet.breed || (pet.species === 'CAT' ? '猫咪' : '狗狗') }} · {{ pet.weightKg }} kg</p><span>{{ pet.notes || '还没有特别备注' }}</span></div></article></div><form class="form-panel" @submit.prevent="createPet"><p class="eyebrow">添加一位新朋友</p><h2>建立宠物档案</h2><label>昵称<input v-model="petDraft.nickname" required placeholder="例如：豆包" /></label><div class="form-split"><label>种类<select v-model="petDraft.species"><option value="DOG">狗狗</option><option value="CAT">猫咪</option></select></label><label>体重（kg）<input v-model="petDraft.weightKg" type="number" min="0.01" step="0.01" required /></label></div><label>品种<input v-model="petDraft.breed" placeholder="例如：比熊" /></label><label>护理备注<textarea v-model="petDraft.notes" placeholder="怕吹风、喜欢慢慢适应……"></textarea></label><button class="primary-button full" :disabled="busy">保存宠物档案</button></form></div></section>

      <section v-else-if="page === 'merchant'" class="merchant-view"><aside class="merchant-sidebar"><div class="merchant-brand"><span class="brand-mark">友</span><div><b>门店工作台</b><small>{{ shop.name }}</small></div></div><button :class="{ active: page === 'merchant' }">今日履约</button><button @click="loadMerchant">刷新数据</button><button @click="logout">退出登录</button></aside><div class="merchant-content"><div class="workspace-head"><p class="eyebrow">{{ new Date().toLocaleDateString('zh-CN', { month: 'long', day: 'numeric', weekday: 'long' }) }}</p><h1>今天的每一位客人，都值得被记住。</h1><p>从预约到完成服务，把门店节奏掌握在手里。</p></div><div class="stat-line"><div><span>今日收款</span><strong>¥{{ money(stats.netReceipts) }}</strong></div><div><span>已完成服务</span><strong>{{ stats.completedOrders || 0 }}</strong></div><div><span>待履约订单</span><strong>{{ merchantOrders.filter((o:any) => ['PENDING_SERVICE','IN_SERVICE'].includes(o.status)).length }}</strong></div></div><h2 class="merchant-section-title">待处理预约</h2><div class="merchant-orders"><article v-for="order in merchantOrders" :key="order.id" class="merchant-order"><div class="merchant-order-time"><b>{{ timeLabel(order.startAt) }}</b><span>{{ order.petNameSnapshot || '宠物' }}</span></div><div class="merchant-order-main"><h3>{{ order.serviceNameSnapshot }}</h3><p>{{ order.petSpeciesSnapshot }} · {{ order.durationMinutesSnapshot }} 分钟 · ¥{{ money(order.payableAmount) }}</p></div><span class="state-pill" :class="String(order.status || '').toLowerCase()">{{ statusLabel(order.status) }}</span><div class="record-actions"><button v-if="order.status === 'PENDING_SERVICE'" class="primary-button mini" @click="merchantAction(order, 'checkin')">核销到店</button><button v-if="order.status === 'IN_SERVICE'" class="primary-button mini" @click="merchantAction(order, 'complete')">完成服务</button><button v-if="['PENDING_SERVICE','IN_SERVICE'].includes(order.status)" class="quiet-button mini" @click="merchantAction(order, 'cancel')">经营取消</button></div></article><div v-if="!merchantOrders.length" class="empty-state">今天还没有待处理预约。</div></div><h2 class="merchant-section-title">正在售卖的服务</h2><div class="merchant-service-list"><div v-for="service in merchantServices" :key="service.id"><span>{{ service.name }}</span><small>{{ service.durationMinutes }} 分钟 · ¥{{ money(service.price) }}</small><i>{{ service.status === 'ON_SALE' ? '在售' : '下架' }}</i></div></div></div></section>
    </main>

    <nav class="bottom-nav"><button :class="{ selected: page === 'home' }" @click="page = 'home'"><span>⌂</span>门店</button><button :class="{ selected: page === 'orders' }" @click="openPrivate('orders')"><span>◷</span>预约</button><button :class="{ selected: page === 'profile' }" @click="openPrivate('profile')"><span>♡</span>宠物</button><button v-if="isMerchant" :class="{ selected: page === 'merchant' }" @click="openPrivate('merchant')"><span>▦</span>工作台</button></nav>
    <div v-if="error" class="error-toast"><span>{{ error }}</span><button @click="error = ''">×</button></div>

    <div v-if="loginOpen" class="modal-backdrop"><form class="login-sheet" @submit.prevent="submitAuth"><button type="button" class="modal-close" @click="loginOpen = false">×</button><div class="login-illustration">🐾</div><p class="eyebrow">{{ registerMode ? '加入宠友生活' : '欢迎回来' }}</p><h2>{{ registerMode ? '给自己和它建一份档案。' : '从今天的护理开始。' }}</h2><label v-if="registerMode">怎么称呼你？<input v-model="credentials.nickname" required placeholder="例如：小林" /></label><label>用户名<input v-model="credentials.username" required placeholder="请输入用户名" /></label><label>密码<input v-model="credentials.password" type="password" required placeholder="请输入密码" /></label><button class="primary-button full" :disabled="busy">{{ registerMode ? '创建账号' : '登录' }}</button><button type="button" class="switch-auth" @click="registerMode = !registerMode">{{ registerMode ? '已有账号？登录' : '第一次来？创建顾客账号' }}</button><p class="login-hint">经营者账号由门店初始化创建</p></form></div>
  </div>
</template>
