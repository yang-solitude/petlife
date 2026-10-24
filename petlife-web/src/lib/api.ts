export type ApiEnvelope<T> = { code: string; message: string; data: T; traceId?: string }

const API_ROOT = import.meta.env.VITE_API_ROOT || '/api/v1'
export const assetUrl = (id: string | number) => `${API_ROOT}/public/files/${id}`
let accessToken = ''

export function setAccessToken(token: string) { accessToken = token }

export class ApiError extends Error {
  status: number
  code: string
  details: unknown
  constructor(message: string, status = 500, code = 'UNKNOWN', details?: unknown) {
    super(message)
    this.status = status
    this.code = code
    this.details = details
  }
}

export async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const token = path.startsWith('/auth/') && path !== '/auth/logout' ? '' : accessToken
  const headers = new Headers(init.headers)
  if (!(init.body instanceof FormData)) headers.set('Content-Type', 'application/json')
  if (token) headers.set('Authorization', `Bearer ${token}`)
  const response = await fetch(`${API_ROOT}${path}`, { ...init, headers })
  const text = await response.text()
  let body: ApiEnvelope<T> | null = null
  try { body = text ? JSON.parse(text) : null } catch { /* the error below is clearer */ }
  if (!response.ok || body?.code !== 'OK') {
    if (response.status === 401 && token === accessToken) accessToken = ''
    throw new ApiError(body?.message || `请求失败（${response.status}）`, response.status, body?.code, body?.data)
  }
  return body.data
}

export const api = {
  shop: () => request<Record<string, any>>('/public/shop'),
  services: (params = '') => request<any>(`/public/services${params}`),
  categories: () => request<any[]>('/public/categories'),
  merchantCategories: () => request<any[]>('/merchant/categories'),
  reviews: () => request<any>('/public/reviews?page=1&size=5'),
  login: (username: string, password: string) => request<any>('/auth/login', { method: 'POST', body: JSON.stringify({ username, password }) }),
  merchantLogin: (username: string, password: string) => request<any>('/auth/merchant/login', { method: 'POST', body: JSON.stringify({ username, password }) }),
  register: (username: string, password: string, nickname: string) => request<any>('/auth/register', { method: 'POST', body: JSON.stringify({ username, password, nickname }) }),
  profile: () => request<any>('/profile'),
  pets: () => request<any[]>('/me/pets'),
  createPet: (payload: any) => request<any>('/me/pets', { method: 'POST', body: JSON.stringify(payload) }),
  availability: (serviceId: string, petId: string, date: string) => request<any>(`/me/booking/availability?serviceId=${serviceId}&petId=${petId}&date=${date}`),
  quote: (payload: any) => request<any>('/me/order-quotes', { method: 'POST', body: JSON.stringify(payload) }),
  createOrder: (payload: any, key: string) => request<any>('/me/orders', { method: 'POST', headers: { 'Idempotency-Key': key }, body: JSON.stringify(payload) }),
  orders: (params = 'page=1&size=30') => request<any>(`/me/orders?${params}`),
  order: (id: string) => request<any>(`/me/orders/${id}`),
  pay: (id: string, key: string) => request<any>(`/me/orders/${id}/mock-payment`, { method: 'POST', headers: { 'Idempotency-Key': key } }),
  cancel: (id: string, reason: string, key: string) => request<any>(`/me/orders/${id}/cancel`, { method: 'POST', headers: { 'Idempotency-Key': key }, body: JSON.stringify({ reason }) }),
  coupons: () => request<any>('/me/coupons?page=1&size=30'),
  merchantOrders: (params = 'page=1&size=30') => request<any>(`/merchant/orders?${params}`),
  merchantServices: () => request<any>('/merchant/services?page=1&size=30'),
  merchantStats: () => request<any>('/merchant/statistics/overview'),
  customerStats: (from?: string, to?: string) => request<any>(`/me/statistics/overview${from && to ? `?from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}` : ''}`),
  serviceStatus: (id: string, status: string, expectedVersion: number) => request<any>(`/merchant/services/${id}/status`, { method: 'PUT', body: JSON.stringify({ status, expectedVersion }) }),
  deleteService: (id: string, expectedVersion: number) => request<any>(`/merchant/services/${id}?expectedVersion=${expectedVersion}`, { method: 'DELETE' }),
  saveService: (id: string | null, payload: any) => request<any>(id ? `/merchant/services/${id}` : '/merchant/services', { method: id ? 'PUT' : 'POST', body: JSON.stringify(payload) }),
  checkIn: (id: string, verificationCode: string, key: string) => request<any>(`/merchant/orders/${id}/check-in`, { method: 'POST', headers: { 'Idempotency-Key': key }, body: JSON.stringify({ verificationCode }) }),
  complete: (id: string, key: string) => request<any>(`/merchant/orders/${id}/complete`, { method: 'POST', headers: { 'Idempotency-Key': key } }),
  merchantCancel: (id: string, reason: string, key: string) => request<any>(`/merchant/orders/${id}/cancel`, { method: 'POST', headers: { 'Idempotency-Key': key }, body: JSON.stringify({ reason }) }),
}

export const newKey = () => crypto.randomUUID()
