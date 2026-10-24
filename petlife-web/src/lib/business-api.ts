import { request } from './api'
import type { Id, Page, Order, Statistics, Category, Service, Slot, Pet, Coupon, Quote } from './types'
const json = (method:string, data?:unknown, key?:string):RequestInit => ({method, body:data===undefined?undefined:JSON.stringify(data), headers:key?{'Idempotency-Key':key}:undefined})
const scope=(merchant:boolean)=>merchant?'merchant':'me'
export const business = {
  orders:(merchant:boolean, params:URLSearchParams)=>request<Page<Order>>(`/${scope(merchant)}/orders?${params}`),
  order:(merchant:boolean,id:Id)=>request<Order>(`/${scope(merchant)}/orders/${id}`),
  stats:(merchant:boolean,from:string,to:string)=>request<Statistics>(`/${scope(merchant)}/statistics/overview?${new URLSearchParams({from:`${from}T00:00:00+08:00`,to:`${to}T00:00:00+08:00`})}`),
  action:(merchant:boolean,id:Id,action:string,key:string,value?:string)=>request<Order>(`/${scope(merchant)}/orders/${id}/${action}`,json('POST',action==='cancel'?{reason:value}:action==='check-in'?{verificationCode:value}:undefined,key)),
  review:(id:Id,rating:number,content:string,key:string)=>request(`/me/orders/${id}/review`,json('POST',{rating,content},key)),
  reviews:(merchant:boolean,page=1)=>request<Page<{id:Id;orderId:Id;rating:number;content:string;createdAt:string;visibility:string}>>(`/${scope(merchant)}/reviews?page=${page}&size=20`),
  categories:()=>request<Category[]>('/merchant/categories'),
  category:(id:Id|null,data:unknown)=>request(id?`/merchant/categories/${id}`:'/merchant/categories',json(id?'PUT':'POST',data)),
  deleteCategory:(id:Id)=>request(`/merchant/categories/${id}`,json('DELETE')),
  services:(page=1)=>request<Page<Service>>(`/merchant/services?page=${page}&size=20`),
  shop:()=>request<Record<string,unknown>&{version:number;operationStatus:string;businessHours:{weekday:number;startTime:string;endTime:string}[]}>('/merchant/shop'),
  saveShop:(data:unknown)=>request('/merchant/shop',json('PATCH',data)),
  operation:(status:string,expectedVersion:number)=>request('/merchant/shop/operation-status',json('PUT',{status,expectedVersion})),
  hours:(items:unknown[],expectedVersion:number)=>request('/merchant/shop/business-hours',json('PUT',{items,expectedVersion})),
  slots:(date:string)=>request<Slot[]>(`/merchant/booking-slots?date=${date}`),
  saveSlots:(date:string,items:unknown[])=>request('/merchant/booking-slots',json('PUT',{date,items})),
  day:(date:string)=>request<{closed:boolean;reason:string}>(`/merchant/booking-day?date=${date}`),
  saveDay:(date:string,closed:boolean,reason:string)=>request('/merchant/booking-day',json('PUT',{date,closed,reason})),
  pets:()=>request<Pet[]>('/me/pets'),
  savePet:(id:Id|null,data:unknown)=>request(id?`/me/pets/${id}`:'/me/pets',json(id?'PATCH':'POST',data)),
  deletePet:(id:Id)=>request(`/me/pets/${id}`,json('DELETE')),
  coupons:(page=1)=>request<Page<Coupon>>(`/me/coupons?page=${page}&size=100`),
  templates:()=>request<Page<{id:Id;name:string;thresholdAmount:number;faceValue:number;issuedCount:number;totalStock:number}>>('/public/coupon-templates?page=1&size=100'),
  claim:(id:Id,key:string)=>request(`/me/coupon-templates/${id}/claim`,json('POST',undefined,key)),
  availability:(serviceId:Id,petId:Id,date:string)=>request<{starts:Slot[];reason?:string;message?:string;serverTime:string}>(`/me/booking/availability?${new URLSearchParams({serviceId:String(serviceId),petId:String(petId),date})}`),
  quote:(data:unknown)=>request<Quote>('/me/order-quotes',json('POST',data)),
  create:(data:unknown,key:string)=>request<Order>('/me/orders',json('POST',data,key)),
  creationResult:(key:string)=>request<Order>(`/me/order-requests/${encodeURIComponent(key)}`),
}
