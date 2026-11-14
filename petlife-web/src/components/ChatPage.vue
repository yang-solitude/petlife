<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref } from 'vue'
import { ApiError, request } from '../lib/api'

const props = defineProps<{ accountId: string; merchant: boolean }>()
const emit = defineEmits<{ unauthorized: [] }>()
type Conversation = { id: string; customerName: string; lastContent: string; unreadCount: string; lastMessageSeq: string }
type Message = { id: string; conversationId: string; seq: string; senderId: string; clientMessageId: string; content: string; createdAt: string }
type Pending = { conversationId: string; clientMessageId: string; content: string; state: 'sending' | 'failed' }
const conversations = ref<Conversation[]>([]), selected = ref(''), messages = ref<Message[]>([])
const pending = ref<Pending[]>([]), draft = ref(''), error = ref(''), status = ref('正在连接'), peerRead = ref('0')
const historyAvailable = ref(false), olderBusy = ref(false), listMore = ref(false), listBusy = ref(false)
const viewport = ref<HTMLElement>(), selectedName = computed(() => props.merchant ? conversations.value.find(c => c.id === selected.value)?.customerName || '顾客咨询' : '与店长聊聊')
const ownPending = computed(() => pending.value.filter(p => p.conversationId === selected.value))
let socket: WebSocket | undefined, stopped = false, reconnect: ReturnType<typeof setTimeout> | undefined
let heartbeat: ReturnType<typeof setInterval> | undefined, refreshTimer: ReturnType<typeof setInterval> | undefined
const pendingTimeouts = new Map<string,ReturnType<typeof setTimeout>>()
let retryDelay = 1000, generation = 0, syncing = false, lastPong = Date.now(), connectGeneration = 0, syncCursor = '0'
const seqCompare = (a: string, b: string) => BigInt(a) < BigInt(b) ? -1 : BigInt(a) > BigInt(b) ? 1 : 0
function failure(e: unknown) {
  if (stopped) return
  error.value = e instanceof Error ? e.message : '暂时无法连接，请稍后重试'
  if (e instanceof ApiError && e.status === 401) { stopped = true; socket?.close(); emit('unauthorized') }
}
async function bottom() { await nextTick(); if (viewport.value) viewport.value.scrollTop = viewport.value.scrollHeight }
function merge(rows: Message[]) {
  const combined = new Map(messages.value.map(m => [m.id, m]))
  rows.filter(m => m.conversationId === selected.value).forEach(m => combined.set(m.id, m))
  messages.value = [...combined.values()].sort((a, b) => seqCompare(a.seq, b.seq))
  const acknowledged = new Set(rows.map(m => m.clientMessageId))
  acknowledged.forEach(key => {clearTimeout(pendingTimeouts.get(key));pendingTimeouts.delete(key)})
  pending.value = pending.value.filter(p => !acknowledged.has(p.clientMessageId))
}
async function loadConversations(more = false) {
  if (stopped || listBusy.value) return
  listBusy.value = true
  try {
    const before = more ? conversations.value[conversations.value.length-1]?.id : undefined
    const rows = await request<Conversation[]>(`/chat/conversations${before ? `?before=${before}` : ''}`)
    if (stopped) return
    if (more) conversations.value = [...conversations.value, ...rows]
    else {
      const map = new Map(conversations.value.map(c => [c.id, c])); rows.forEach(c => map.set(c.id, c))
      conversations.value = [...map.values()].sort((a,b) => seqCompare(b.id,a.id))
    }
    listMore.value = rows.length === 50
  } catch(e) { failure(e) } finally { listBusy.value = false }
}
async function markRead() {
  if (document.hidden || !selected.value || !messages.value.length) return
  const id = selected.value, seq = syncCursor
  try {
    await request(`/chat/conversations/${id}/read`, { method: 'PUT', body: JSON.stringify({ seq }) })
    const c = conversations.value.find(c => c.id === id)
    if (c && seqCompare(seq, c.lastMessageSeq) >= 0) c.unreadCount = '0'
  } catch(e) { failure(e) }
}
async function choose(id: string) {
  const version = ++generation
  selected.value = id; messages.value = []; peerRead.value = '0'; syncCursor = '0'; error.value = ''
  try {
    const result = await request<{items: Message[]; peerReadSeq: string}>(`/chat/conversations/${id}/messages`)
    if (stopped || version !== generation) return
    merge(result.items); peerRead.value = result.peerReadSeq; historyAvailable.value = result.items.length === 50
    syncCursor = result.items[result.items.length-1]?.seq || '0'
    await bottom(); await markRead(); await sync()
  } catch(e) { failure(e) }
}
async function sync() {
  if (syncing || stopped || !selected.value) return
  syncing = true
  const id = selected.value, version = generation
  try {
    let cursor = syncCursor
    for (;;) {
      const result = await request<{items: Message[]; peerReadSeq: string}>(`/chat/conversations/${id}/messages?after=${cursor}`)
      if (stopped || version !== generation) return
      merge(result.items); peerRead.value = result.peerReadSeq
      if(result.items.length) syncCursor = result.items[result.items.length-1].seq
      if (result.items.length < 50) break
      cursor = syncCursor
    }
    await markRead()
  } catch(e) { failure(e) } finally { syncing = false }
}
async function older() {
  if (olderBusy.value || !messages.value.length) return
  olderBusy.value = true
  const version = generation, height = viewport.value?.scrollHeight || 0
  try {
    const result = await request<{items: Message[]}>(`/chat/conversations/${selected.value}/messages?before=${messages.value[0].seq}`)
    if (version !== generation || stopped) return
    merge(result.items); historyAvailable.value = result.items.length === 50
    await nextTick(); if (viewport.value) viewport.value.scrollTop += viewport.value.scrollHeight - height
  } catch(e) { failure(e) } finally { olderBusy.value = false }
}
function attempt(p: Pending) {
  p.state = 'sending'; error.value = ''
  if (!socket || socket.readyState !== WebSocket.OPEN) { p.state = 'failed'; error.value = '连接尚未恢复，可稍后重试这条消息'; return }
  socket.send(JSON.stringify({ type: 'send', ...p }))
  clearTimeout(pendingTimeouts.get(p.clientMessageId))
  pendingTimeouts.set(p.clientMessageId,setTimeout(() => { if(p.state==='sending')p.state='failed';pendingTimeouts.delete(p.clientMessageId) },10000))
}
function send() {
  const content = draft.value.trim()
  if (!selected.value || !content || content.length > 2000) return
  const p: Pending = { conversationId: selected.value, clientMessageId: crypto.randomUUID(), content, state: 'sending' }
  pending.value.push(p); draft.value = ''; attempt(pending.value[pending.value.length-1]); void bottom()
}
async function connect() {
  if (stopped) return
  const attemptGeneration = ++connectGeneration
  try {
    const grant = await request<{ticket: string}>('/chat/ticket', { method: 'POST' })
    if (stopped || attemptGeneration !== connectGeneration) return
    const root = new URL(import.meta.env.VITE_API_ROOT || '/api/v1', location.origin)
    root.pathname = root.pathname.replace(/\/$/, '') + '/chat/ws'; root.protocol = root.protocol === 'https:' ? 'wss:' : 'ws:'
    root.search = new URLSearchParams({ticket: grant.ticket}).toString()
    const ws = new WebSocket(root); socket = ws
    ws.onopen = () => { status.value = '已连接'; retryDelay = 1000; lastPong = Date.now(); void sync(); void loadConversations() }
    ws.onmessage = event => {
      try {
        const data = JSON.parse(event.data)
        if (data.type === 'pong') lastPong = Date.now()
        if (data.type === 'message' || data.type === 'ack') {
          const m = data.message as Message
          if (m.conversationId === selected.value) { merge([m]); void bottom(); void sync() }
          else pending.value = pending.value.filter(p => p.clientMessageId !== m.clientMessageId)
          void loadConversations()
        }
        if (data.type === 'read' && data.conversationId === selected.value && data.accountId !== props.accountId && seqCompare(data.seq,peerRead.value)>0) peerRead.value = data.seq
        if (data.type === 'error') {
          error.value = data.message; pending.value.forEach(p => { if(p.state === 'sending')p.state = 'failed' })
          if (['TOKEN_REVOKED','UNAUTHENTICATED'].includes(data.code)) { stopped = true; ws.close(); emit('unauthorized') }
        }
      } catch { error.value = '消息同步异常，正在重新拉取记录'; void sync() }
    }
    ws.onclose = () => {
      if (stopped || socket !== ws) return
      status.value = '连接中断，正在重连'; pending.value.forEach(p => { if(p.state === 'sending')p.state = 'failed' }); scheduleReconnect()
    }
    ws.onerror = () => ws.close()
  } catch(e) { failure(e); scheduleReconnect() }
}
function scheduleReconnect() {
  if(stopped)return
  clearTimeout(reconnect); reconnect = setTimeout(() => { void connect() }, retryDelay)
  retryDelay = Math.min(retryDelay * 2, 30000)
}
function visible() { if(!document.hidden){void sync();void loadConversations()} }
onMounted(async () => {
  try {
    if (!props.merchant) await request('/chat/conversations', {method:'POST'})
    if(stopped)return
    await loadConversations()
    if(conversations.value.length) await choose(conversations.value[0].id)
    if(stopped)return
    void connect()
    heartbeat = setInterval(() => {
      if(socket?.readyState === WebSocket.OPEN){if(Date.now()-lastPong>65000)socket.close();else socket.send(JSON.stringify({type:'ping'}))}
    },20000)
    refreshTimer = setInterval(() => { if(!document.hidden){void sync();void loadConversations()} },15000)
    document.addEventListener('visibilitychange',visible)
  } catch(e) { failure(e) }
})
onUnmounted(() => { stopped = true; generation++;connectGeneration++; clearTimeout(reconnect);clearInterval(heartbeat);clearInterval(refreshTimer);pendingTimeouts.forEach(clearTimeout);pendingTimeouts.clear();socket?.close();document.removeEventListener('visibilitychange',visible) })
</script>

<template>
  <section class="workspace-view chat-workspace">
    <header class="workspace-head"><div><h1>{{ merchant ? '顾客咨询' : '联系店长' }}</h1><p>预约安排、护理需求，都可以在这里沟通。</p></div><small role="status">{{ status }}</small></header>
    <p v-if="error" class="inline-error" role="alert">{{ error }}</p>
    <div class="chat-layout">
      <aside class="chat-conversations" aria-label="咨询会话">
        <p v-if="!conversations.length">暂无咨询，顾客发起咨询后会显示在这里。<button @click="loadConversations()">刷新</button></p>
        <button v-for="c in conversations" :key="c.id" :class="{active:selected===c.id}" @click="choose(c.id)"><strong>{{ merchant ? c.customerName : '门店店长' }}</strong><span v-if="Number(c.unreadCount)" class="chat-unread">{{ c.unreadCount }}</span><small>{{ c.lastContent || '发送第一条消息' }}</small></button>
        <button v-if="listMore" :disabled="listBusy" @click="loadConversations(true)">更多会话</button>
      </aside>
      <div class="chat-panel">
        <header><h2>{{ selected ? selectedName : '选择一位顾客开始回复' }}</h2><small>消息发送成功后会保存到聊天记录</small></header>
        <div ref="viewport" class="chat-messages" aria-label="聊天记录">
          <button v-if="historyAvailable" class="chat-history" :disabled="olderBusy" @click="older">{{ olderBusy?'正在加载…':'查看更早消息' }}</button>
          <p v-if="selected&&!messages.length" class="chat-empty">告诉店长你的需求，例如宠物体重、护理偏好或预计到店时间。</p>
          <article v-for="m in messages" :key="m.id" class="chat-message" :class="{own:m.senderId===accountId}">
            <small>{{ m.senderId===accountId?'我':selectedName }} · {{ new Date(m.createdAt).toLocaleString('zh-CN', {timeZone:'Asia/Shanghai'}) }}</small><p>{{ m.content }}</p>
            <small v-if="m.senderId===accountId">{{ seqCompare(m.seq,peerRead)<=0?'已读':'已发送' }}</small>
          </article>
          <article v-for="p in ownPending" :key="p.clientMessageId" class="chat-message own"><p>{{ p.content }}</p><small v-if="p.state==='sending'">发送中…</small><button v-else @click="attempt(p)">发送未确认，点击重试</button></article>
        </div>
        <form class="chat-composer" @submit.prevent="send"><label for="chat-draft">发送消息</label><textarea id="chat-draft" v-model="draft" :disabled="!selected" maxlength="2000" rows="3" placeholder="输入护理需求或预约问题…" @keydown.ctrl.enter.prevent="send"/><div><small>{{ draft.length }}/2000 · Ctrl + Enter 发送</small><button type="submit" class="primary-button" :disabled="!selected||!draft.trim()">发送</button></div></form>
      </div>
    </div>
  </section>
</template>

<style scoped>
.chat-workspace{max-width:1200px;margin:auto}.chat-layout{display:grid;grid-template-columns:260px minmax(0,1fr);border:1px solid var(--line);background:var(--white);min-height:520px}.chat-conversations{border-right:1px solid var(--line);max-height:650px;overflow:auto}.chat-conversations>button{display:block;width:100%;text-align:left;padding:20px;border:0;border-bottom:1px solid var(--line);background:transparent;color:var(--night)}.chat-conversations>button.active{background:var(--blue-wash);box-shadow:inset 4px 0 var(--night)}.chat-conversations small{display:block;margin-top:9px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;color:var(--muted)}.chat-conversations>p{padding:20px;line-height:1.8}.chat-unread{float:right;background:var(--orange);padding:1px 7px;border-radius:12px;font-size:12px}.chat-panel{min-width:0;display:flex;flex-direction:column}.chat-panel>header{padding:18px 24px;border-bottom:1px solid var(--line)}.chat-panel h2{font-size:20px;margin:0 0 6px}.chat-panel small{color:var(--muted);font-size:12px}.chat-messages{height:400px;overflow:auto;padding:24px;display:flex;flex-direction:column;gap:18px;overscroll-behavior:contain}.chat-message{align-self:flex-start;max-width:85%}.chat-message.own{align-self:flex-end;text-align:right}.chat-message p{padding:12px 16px;margin:6px 0;background:var(--blue-wash);border-radius:12px;white-space:pre-wrap;overflow-wrap:anywhere;text-align:left;line-height:1.7}.chat-message.own p{background:#d9ebe2}.chat-message button,.chat-history{border:0;background:transparent;color:var(--orange-dark);font-size:12px;padding:5px}.chat-composer{padding:16px 24px;border-top:1px solid var(--line)}.chat-composer label{display:block;font-size:13px;margin-bottom:8px}.chat-composer textarea{width:100%;resize:vertical;max-height:200px;min-height:70px;border:1px solid var(--line);border-radius:6px;padding:10px;background:var(--white)}.chat-composer>div{display:flex;justify-content:space-between;align-items:center;margin-top:10px;gap:12px}.chat-empty{color:var(--muted);line-height:1.8}.chat-workspace .workspace-head{display:flex;justify-content:space-between;align-items:center;gap:15px}@media(max-width:700px){.chat-layout{grid-template-columns:1fr}.chat-conversations{max-height:145px;border-right:0;border-bottom:1px solid var(--line)}.chat-conversations>button{padding:12px 18px}.chat-messages{height:350px;padding:16px}.chat-composer{padding:14px}.chat-workspace .workspace-head{align-items:flex-start;flex-direction:column}.chat-message{max-width:94%}}
</style>
