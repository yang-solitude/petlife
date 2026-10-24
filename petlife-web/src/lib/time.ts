export function instant(value: string) { return Date.parse(/[zZ]$|[+-]\d\d:\d\d$/.test(value) ? value : `${value}+08:00`) }
export function shanghaiDate(value: Date = new Date()) { return new Intl.DateTimeFormat('sv-SE', {timeZone:'Asia/Shanghai',year:'numeric',month:'2-digit',day:'2-digit'}).format(value) }
export function addDays(date: string, days: number) { const d=new Date(`${date}T12:00:00+08:00`); d.setTime(d.getTime()+days*86400000); return shanghaiDate(d) }
export function displayTime(value?: string) { return value ? new Intl.DateTimeFormat('zh-CN',{timeZone:'Asia/Shanghai',hour:'2-digit',minute:'2-digit',hour12:false}).format(new Date(instant(value))) : '' }
export function displayDateTime(value?: string) { return value ? new Intl.DateTimeFormat('zh-CN',{timeZone:'Asia/Shanghai',year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',hour12:false}).format(new Date(instant(value))) : '' }
export const amount = (value?: number) => Number(value || 0).toFixed(2)
export const statuses: Record<string,string> = {PENDING_PAYMENT:'待付款',PENDING_SERVICE:'待到店',IN_SERVICE:'服务中',COMPLETED:'已完成',CANCELLED:'已取消',CLOSED:'已关闭',NO_SHOW:'爽约'}
