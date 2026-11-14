<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { api, ApiError, setAccessToken, assetUrl } from './lib/api'
import BookingPage from './components/BookingPage.vue'
import OrderWorkspace from './components/OrderWorkspace.vue'
import PetPage from './components/PetPage.vue'
import ChatPage from './components/ChatPage.vue'
import CouponPage from './components/CouponPage.vue'
import MerchantSettings from './components/MerchantSettings.vue'
import type { Order, Service, Pet, Category } from './lib/types'
import { shanghaiDate } from './lib/time'

type LoginRole = 'USER' | 'MERCHANT'
const loginRole = ref<LoginRole>('USER')
const tokenKey = () => loginRole.value === 'MERCHANT' ? 'petlife_merchant_token' : 'petlife_user_token'

type User = { id?: string; nickname?: string; username?: string; role?: 'USER' | 'MERCHANT' }
const token = ref(localStorage.getItem(tokenKey()) || '')
// Each explicit login entrance owns its session; legacy unscoped sessions are discarded.
localStorage.removeItem('petlife_token')
setAccessToken(token.value)
const user = ref<User | null>(null)
const page = ref('home')
const merchantTab = ref('orders')
const createdOrder = ref<Order|null>(null)
const busy = ref(false)
const error = ref('')
const shop = ref<any>({ name: '宠友生活', description: '把每一次护理，变成宠物愿意记住的好事。' })
const services = ref<any[]>([])
const publicCategories = ref<Category[]>([])
const categoryFilter=ref(''),serviceSearch=ref(''),speciesFilter=ref('')
const shownServices=computed(()=>services.value.filter(s=>(!categoryFilter.value||String(s.categoryId)===categoryFilter.value)&&(!speciesFilter.value||s.petSpecies===speciesFilter.value)&&(!serviceSearch.value||s.name.includes(serviceSearch.value))))
const pets = ref<any[]>([])
const orders = ref<any[]>([])
const coupons = ref<any[]>([])
const selectedService = ref<any>(null)
const totalOrders=ref(0)
const loginOpen = ref(!token.value)
const registerMode = ref(false)
const credentials = ref({ username: '', password: '', nickname: '' })
const statusText = ref('正在连接门店…')
let lastErrorAt = 0
let sessionGeneration=0

const isMerchant = computed(() => user.value?.role === 'MERCHANT')
const firstName = computed(() => user.value?.nickname || user.value?.username || '朋友')
const orderCount = computed(() => totalOrders.value)

function flash(message: string) { ElMessage({ message, type: 'success' }) }
function fail(err: unknown) {
  if (err instanceof ApiError && err.status === 401 && token.value) logout()
  error.value = err instanceof ApiError ? err.message : '暂时无法连接服务，请检查后端是否已启动。'
  const now = Date.now()
  if (now - lastErrorAt > 1600) {
    ElMessage({ message: error.value, type: 'error' })
    lastErrorAt = now
  }
}
function money(value: any) { return Number(value || 0).toFixed(2) }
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
    if (servicesResult.status === 'fulfilled') {
      const all = [...(servicesResult.value.items || [])]
      let catalogPage = 2
      while(all.length < Number(servicesResult.value.total)) {
        const next = await api.services(`?page=${catalogPage++}&size=30`)
        if(!next.items?.length)break
        all.push(...next.items)
      }
      services.value = all
    }
    else fail(servicesResult.reason)
    publicCategories.value=await api.categories()
  } catch(e) {fail(e)} finally { busy.value = false }
}
async function loadPrivate() {
  if (!token.value) return false
  const generation=sessionGeneration
  try {
    const profile=await api.profile()
    if(generation!==sessionGeneration)return false
    user.value = profile
    if (user.value?.role !== loginRole.value) {
      localStorage.removeItem(tokenKey())
      localStorage.removeItem('petlife_token')
      token.value = ''
      setAccessToken('')
      user.value = null
      loginOpen.value = true
      throw new ApiError('登录身份不匹配，请使用对应入口重新登录', 403, 'LOGIN_ROLE_MISMATCH')
    }
    if (isMerchant.value) {
      pets.value = []
      orders.value = []
      coupons.value = []
      page.value = 'merchant'
      return true
    }
    const [petData, orderData, couponData] = await Promise.all([api.pets(), api.orders(), api.coupons()])
    if(generation!==sessionGeneration)return false
    pets.value = petData || []
    orders.value = orderData.items || []
    totalOrders.value=Number(orderData.total||0)
    coupons.value = couponData.items || []
    return true
  } catch (e) { if(generation===sessionGeneration)fail(e); return false }
}
async function submitAuth() {
  busy.value = true
  try {
    const result = registerMode.value
      ? await api.register(credentials.value.username, credentials.value.password, credentials.value.nickname)
      : loginRole.value === 'MERCHANT'
        ? await api.merchantLogin(credentials.value.username, credentials.value.password)
        : await api.login(credentials.value.username, credentials.value.password)
    if (registerMode.value) { registerMode.value = false; credentials.value.password = ''; flash('顾客账号已创建，请登录'); return }
    if (result.account?.role !== loginRole.value) throw new ApiError('登录身份不匹配，请切换登录入口', 403, 'LOGIN_ROLE_MISMATCH')
    token.value = result.accessToken
    localStorage.setItem(tokenKey(), token.value)
    page.value = loginRole.value === 'MERCHANT' ? 'merchant' : 'home'
    setAccessToken(token.value)
    credentials.value.password = ''
    error.value = ''
    loginOpen.value = false
    if (await loadPrivate()) flash(isMerchant.value ? '欢迎回来，已进入门店工作台' : '欢迎回来，今天也照顾好你的朋友')
  } catch (e) { fail(e) } finally { busy.value = false }
}
function logout() {
  sessionGeneration++;totalOrders.value=0
  createdOrder.value=null
  localStorage.removeItem(tokenKey())
  localStorage.removeItem('petlife_token')
  token.value = ''
  setAccessToken('')
  user.value = null
  pets.value = []; orders.value = []; coupons.value = []
  selectedService.value = null
  error.value = ''
  page.value = 'home'
  loginRole.value = 'USER'
  registerMode.value = false
  credentials.value = { username: '', password: '', nickname: '' }
  loginOpen.value = true
}

async function switchLoginRole(role: LoginRole) {
  sessionGeneration++;totalOrders.value=0
  createdOrder.value=null
  loginRole.value = role
  registerMode.value = false
  credentials.value = { username: '', password: '', nickname: '' }
  user.value = null
  pets.value = []; orders.value = []; coupons.value = []
  selectedService.value = null
  error.value = ''
  page.value = 'home'
  token.value = ''
  setAccessToken('')
  localStorage.removeItem('petlife_token')
  loginOpen.value = true
}
function openRegistration() {
  loginRole.value = 'USER'
  registerMode.value = !registerMode.value
  credentials.value.password = ''
  error.value = ''
}

async function startBooking(service: any) {
  if (!token.value) { loginOpen.value = true; return }
  if (!await loadPrivate() || isMerchant.value) return
  selectedService.value = service
  page.value = 'book'
}
async function openPrivate(target: string) {
  if (!token.value) { loginOpen.value = true; return }
  if (!user.value && !await loadPrivate()) return
  if (isMerchant.value) {
    page.value = target === 'chat' ? 'chat' : 'merchant'
  } else {
    page.value = target === 'merchant' ? 'home' : target
    if(target!=='orders')createdOrder.value=null
  }
}
function booked(order:Order) { createdOrder.value=order;page.value='orders' }
async function configurationChanged() { await loadPublic() }
function refreshVisibleHome(){if(document.visibilityState==='visible'&&page.value==='home')void loadPublic()}
onMounted(async () => { await loadPublic(); await loadPrivate();document.addEventListener('visibilitychange',refreshVisibleHome);window.addEventListener('focus',refreshVisibleHome) })
onUnmounted(()=>{document.removeEventListener('visibilitychange',refreshVisibleHome);window.removeEventListener('focus',refreshVisibleHome)})
</script>

<template>
  <div class="app-shell">
    <header class="topbar">
      <button class="brand" @click="page = 'home'" aria-label="返回首页"><span class="brand-mark">友</span><span><b>宠友生活</b><small>一间认真照顾宠物的店</small></span></button>
      <div class="top-status"><span class="status-dot" :class="{ live: !busy }"></span>{{ statusText }}</div>
      <div class="top-actions"><button v-if="token" class="text-button" @click="loginOpen = true">切换身份</button><button v-if="token" class="user-chip" @click="openPrivate(isMerchant ? 'merchant' : 'profile')"><span class="avatar">{{ firstName.slice(0, 1) }}</span>{{ firstName }}</button><button v-else class="text-button" @click="loginOpen = true">{{ loginRole === 'MERCHANT' ? '店长登录' : '登录 / 注册' }}</button></div>
    </header>

    <main class="page-wrap">
      <section v-if="page === 'home'" class="home-view">
        <div class="hero-grid">
          <div class="hero-copy"><p class="eyebrow">今天，给它一点被认真对待的时间</p><h1>让每一次护理，<br><em>都被好好记住。</em></h1><p class="hero-note">{{ shop.description || '从洗护、美容到到店照料，我们把时间、名额和宠物的习惯都安排妥当。' }}</p><div class="hero-actions"><button class="primary-button" @click="scrollServices">挑一个护理时段</button><button class="quiet-button" @click="openPrivate('orders')">{{ isMerchant ? '进入门店工作台' : '查看我的预约' }} <span v-if="!isMerchant">({{ orderCount }})</span></button></div></div>
          <div class="care-card"><div class="care-card-top"><span>今日护理卡</span><span class="card-date">{{ new Date().toLocaleDateString('zh-CN', { timeZone: 'Asia/Shanghai', month: 'long', day: 'numeric' }) }}</span></div><div class="pet-portrait">🐶</div><div class="care-card-name">让它舒服地回家</div><div class="care-card-line"><span>门店</span><b>{{ shop.name }}</b></div><div class="care-card-line"><span>状态</span><b class="mint-text">{{ shop.operationStatus === 'PAUSED' ? '暂停新预约' : '正在接待' }}</b></div><div class="card-stamp">PET<br>CARE</div></div>
        </div>
        <div class="quiet-ribbon"><span>店里现在有 {{ services.length }} 项护理服务</span><span>｜</span><span>提前 60 分钟预约，给彼此留一点余地</span></div>
        <section id="services" class="services-section"><div class="section-heading"><div><p class="eyebrow">把时间留给它</p><h2>今天想让谁变得更舒服？</h2></div><span class="section-note">每项服务都会显示真实时长与可约名额</span></div><div class="filter-row"><label>服务分类<select v-model="categoryFilter"><option value="">全部分类</option><option v-for="c in publicCategories" :key="c.id" :value="String(c.id)">{{c.name}}</option></select></label><label>宠物种类<select v-model="speciesFilter"><option value="">全部种类</option><option value="DOG">狗狗</option><option value="CAT">猫咪</option></select></label><label>搜索服务<input v-model="serviceSearch" placeholder="输入服务名称" /></label></div><div v-if="!shownServices.length && !busy" class="empty-state">还没有可预约的服务，稍后再来看看。</div><div class="service-list"><article v-for="service in shownServices" :key="service.id" class="service-row"><img v-if="service.coverAssetId" class="service-thumb" :src="assetUrl(service.coverAssetId)" :alt="service.name"/><div v-else class="service-icon" :class="service.petSpecies === 'CAT' ? 'cat' : 'dog'">{{ service.petSpecies === 'CAT' ? '🐈' : '🐕' }}</div><div class="service-main"><h3>{{ service.name }}</h3><p>{{ service.description || '温柔、耐心，按宠物状态完成每一步。' }}</p><div class="service-meta"><span>{{ service.durationMinutes }} 分钟</span><span>{{ service.petSpecies === 'CAT' ? '猫咪适用' : '狗狗适用' }}</span><span>{{ service.minWeightKg }}–{{ service.maxWeightKg }} kg</span></div></div><div class="service-price"><strong>¥{{ money(service.price) }}</strong><button v-if="!isMerchant" class="outline-button" @click="startBooking(service)">预约</button></div></article></div></section>
        <section class="story-strip"><div><span class="story-mark">✦</span><h2>熟悉的店，熟悉的手。</h2></div><p>每次服务都会留下清晰的预约记录。你知道它什么时候来、做了什么，也知道下一次该怎么照顾。</p><button v-if="!isMerchant" class="quiet-button" @click="openPrivate('profile')">管理宠物档案</button></section>
      </section>

      <BookingPage v-else-if="page === 'book' && selectedService" :service="selectedService as Service" :pets="pets as Pet[]" @created="booked" @back="page='home'" @pets="page='profile'" @unauthorized="logout" />

      <OrderWorkspace v-else-if="page === 'orders' && !isMerchant" :merchant="false" :initial-order="createdOrder" @changed="loadPrivate" @unauthorized="logout" />

      <PetPage v-else-if="page === 'profile' && !isMerchant" @changed="loadPrivate" @unauthorized="logout" />

      <ChatPage v-else-if="page === 'chat' && user" :key="String(user.id)" :account-id="String(user.id)" :merchant="isMerchant" @unauthorized="logout" />
      <section v-else-if="page === 'merchant' && isMerchant" class="merchant-view"><aside class="merchant-sidebar"><div class="merchant-brand"><span class="brand-mark">友</span><div><b>门店工作台</b><small>{{shop.name}}</small></div></div><button :class="{active:merchantTab==='orders'}" @click="merchantTab='orders'">订单与日月汇总</button><button :class="{active:merchantTab==='settings'}" @click="merchantTab='settings'">服务与排班管理</button><button @click="logout">退出登录</button></aside><div class="merchant-content"><OrderWorkspace v-if="merchantTab==='orders'" :merchant="true" @unauthorized="logout"/><MerchantSettings v-else @changed="configurationChanged" @unauthorized="logout"/></div></section>
      <CouponPage v-else-if="page==='coupons' && !isMerchant" @changed="loadPrivate" @unauthorized="logout" />
    </main>

    <nav class="bottom-nav"><button :class="{selected:page==='chat'}" @click="openPrivate('chat')"><span>聊</span>咨询</button><button v-if="!isMerchant" :class="{selected:page==='coupons'}" @click="openPrivate('coupons')"><span>券</span>优惠券</button><button :class="{ selected: page === 'home' }" @click="page = 'home'"><span>⌂</span>门店</button><button v-if="!isMerchant" :class="{ selected: page === 'orders' }" @click="openPrivate('orders')"><span>◷</span>预约</button><button v-if="!isMerchant" :class="{ selected: page === 'profile' }" @click="openPrivate('profile')"><span>♡</span>宠物</button><button v-if="isMerchant" :class="{ selected: page === 'merchant' }" @click="openPrivate('merchant')"><span>▦</span>工作台</button></nav>
    <div v-if="error" class="error-toast"><span>{{ error }}</span><button @click="error = ''">×</button></div>

    <div v-if="loginOpen" class="modal-backdrop"><form class="login-sheet" @submit.prevent="submitAuth"><button type="button" class="modal-close" @click="loginOpen = false">×</button><div class="login-illustration">🐾</div><p class="eyebrow">{{ registerMode ? '顾客注册' : loginRole === 'MERCHANT' ? '店长登录' : '顾客登录' }}</p><h2>{{ registerMode ? '给自己和它建一份档案。' : loginRole === 'MERCHANT' ? '开始今天的门店经营。' : '从今天的护理开始。' }}</h2><label v-if="registerMode">怎么称呼你？<input v-model="credentials.nickname" required placeholder="例如：小林" /></label><label>用户名<input v-model="credentials.username" :autocomplete="registerMode ? 'off' : 'username'" required :placeholder="loginRole === 'MERCHANT' ? '请输入店长用户名' : '请输入顾客用户名'" /></label><label>密码<input v-model="credentials.password" type="password" :autocomplete="registerMode ? 'new-password' : 'current-password'" minlength="8" maxlength="64" required placeholder="请输入密码" /></label><button class="primary-button full" :disabled="busy">{{ registerMode ? '创建顾客账号' : loginRole === 'MERCHANT' ? '登录门店工作台' : '顾客登录' }}</button><div class="auth-options"><button v-if="loginRole === 'USER'" type="button" class="switch-auth" :disabled="busy" @click="openRegistration">{{ registerMode ? '已有账号？登录' : '注册顾客账号' }}</button><button type="button" class="switch-auth" :disabled="busy" @click="switchLoginRole(loginRole === 'USER' ? 'MERCHANT' : 'USER')">{{ loginRole === 'USER' ? '我是店长' : '返回顾客登录' }}</button></div><p class="login-hint">{{ loginRole === 'MERCHANT' ? '仅供本店店长登录，顾客请返回顾客入口' : registerMode ? '注册后即可预约护理、管理宠物档案' : '使用注册的顾客账号登录' }}</p></form></div>
  </div>
</template>
