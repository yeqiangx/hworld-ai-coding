import type { Booking } from '../api'

// One unfinished request per signed-in account and room type in this tab.
// Do not store contact details, session tokens, or the order response.
type Receipt = Pick<Booking, 'requestId' | 'start' | 'end' | 'other'>

export function receiptKey(owner: string, type: string) {
  return 'qixu.pending.' + owner + '.' + type
}

export function readReceipt(key: string): Receipt | undefined {
  const value = sessionStorage.getItem(key)
  if (!value) return
  const r: Receipt = JSON.parse(value)
  const validDay = (s: string) => /^\d{4}-\d{2}-\d{2}$/.test(s) && Number.isFinite(Date.parse(s))
  if (
    !/^[0-9a-f]{32}$/.test(r.requestId) ||
    !validDay(r.start) ||
    !validDay(r.end) ||
    r.end <= r.start ||
    typeof r.other !== 'boolean'
  )
    throw Error('Invalid booking receipt')
  return r
}

export function reserveKey(key: string, dates: Omit<Receipt, 'requestId'>) {
  const requestId =
    readReceipt(key)?.requestId ??
    Array.from(crypto.getRandomValues(new Uint8Array(16)), (n) =>
      n.toString(16).padStart(2, '0'),
    ).join('')
  const { start, end, other } = dates
  sessionStorage.setItem(key, JSON.stringify({ requestId, start, end, other }))
  return requestId
}

export function clearReceipt(key: string, requestId: string) {
  if (readReceipt(key)?.requestId === requestId) sessionStorage.removeItem(key)
}
