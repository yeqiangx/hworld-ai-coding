import type { Order, Board, Room } from '../api'
export const states = {
  RESERVED: '待入住',
  CHECKED_IN: '已入住',
  COMPLETED: '已完成',
  CANCELLED: '已取消',
  NO_SHOW: '未到店',
}
export const physical = { CLEAN: '空净', DIRTY: '待清洁', OCCUPIED: '在住' }
export const stamp = (time?: string) => time?.replace('T', ' ') || '—'
export const short = (time: string) => stamp(time).slice(5, 16)
export const pending = (o: Order) => o.status === 'RESERVED'
export const staying = (o: Order) => o.status === 'CHECKED_IN'
export const past = (o: Order, b: Board) => staying(o) && o.checkOutAt < b.now
export const flag = (o: Order, b: Board) =>
  pending(o)
    ? o.waiting
      ? b.now >= o.checkOutAt
        ? '待安排 · 转人工'
        : '已到店待安排'
      : o.overdue
        ? '超保留'
        : o.start < b.days[0]
          ? '跨午夜待接待'
          : ''
    : past(o, b)
      ? '逾期未退'
      : staying(o) && o.end === b.days[0]
        ? '今日待退'
        : ''
export const active = (r: Room, b: Board) =>
  b.orders
    .filter((o) => o.roomNo === r.roomNo && (pending(o) || staying(o)))
    .sort((a, c) => a.start.localeCompare(c.start))
export const risk = (r: Room, b: Board) => {
  const orders = active(r, b)
  return [
    r.status === 'DIRTY' ? '清洁未确认' : '',
    orders.some((o) => pending(o) && o.start < b.days[0]) ? '前夜待接待' : '',
    orders.some((o) => past(o, b))
      ? '逾期未退'
      : orders.some((o) => staying(o) && o.end <= b.days[0])
        ? '前客未退'
        : '',
    orders.some((o) => o.waiting && pending(o)) ? '已到店待安排' : '',
    orders.some((o) => pending(o) && o.overdue) ? '超保留' : '',
    orders.length > 1 ? '须复核前序权益' : '',
  ]
    .filter(Boolean)
    .join(' · ')
}
