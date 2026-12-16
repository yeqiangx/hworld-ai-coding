import { test, before } from 'node:test'
import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'

const port = process.env.QA_PORT ?? '18081'
const api = 'http://127.0.0.1:' + port + '/api'
const guests = [],
  desks = []
let today, hotel, desk, second, type
const day = (n) => new Date(Date.parse(today) + n * 86400000).toISOString().slice(0, 10)
const at = (n, time) => day(n) + 'T' + time + ':00'
const path = (order) => '/orders/' + order.id
const reason = { reason: '住客主动取消' }

async function request(actor, route, body, method = body ? 'POST' : 'GET') {
  const headers = { 'Content-Type': 'application/json' }
  if (actor) headers.Authorization = 'Bearer ' + actor.token
  const res = await fetch(api + route, {
    method,
    headers,
    body: JSON.stringify(body),
    redirect: 'error',
    signal: AbortSignal.timeout(10000),
  })
  const data = await res.json()
  if (!res.ok) {
    assert.ok(res.status >= 400 && res.status < 500, route + ' HTTP ' + res.status)
    assert.match(data.message, /[\u3400-\u9fff]/, route)
  }
  return { ok: res.ok, status: res.status, data, route }
}
function success(r) {
  assert.ok(r.ok, r.route + ' HTTP ' + r.status + ' ' + (r.data.message ?? ''))
  return r.data
}
async function get(...args) {
  return success(await request(...args))
}
async function reject(...args) {
  const r = await request(...args)
  assert.equal(r.ok, false, r.route + ' 应拒绝请求')
  return r.data
}
function login(username, role) {
  return get(null, '/login', { username, role, password: 'Stay2026!' })
}
function search(actor, a, b, params = {}) {
  return get(
    actor,
    '/hotels?' + new URLSearchParams({ start: day(a), end: day(b), other: false, ...params }),
  )
}
async function quote(actor, a, b, other = false, id = hotel.id) {
  const h = (await search(actor, a, b, { other })).find((x) => x.id === id)
  assert.ok(h, '售罄酒店也应返回')
  return h
}
function room(h, id = type.id) {
  const t = h.types.find((x) => x.id === id)
  assert.ok(t, '售罄房型也应返回')
  return t
}
function payload(actor, h, a, b, guest = actor, t = room(h)) {
  const { checkInAt, checkOutAt, holdUntil, deadline } = h.terms
  return {
    typeId: t.id,
    start: day(a),
    end: day(b),
    other: actor !== guest,
    guestName: guest.user.name,
    guestPhone: guest.user.phone,
    requestId: randomUUID(),
    price: t.price,
    checkInAt,
    checkOutAt,
    holdUntil,
    deadline,
  }
}
function privateOrder(o) {
  for (const key of Object.keys(o)) assert.doesNotMatch(key, /room(No|Number|Id)|assignedRoom/i)
  assert(!('arrivalReason' in o))
  return o
}
async function book(actor, p) {
  return privateOrder(await get(actor, '/orders', p))
}
async function cancel(actor, o) {
  const result = privateOrder(await get(actor, path(o) + '/cancel', reason))
  assert.equal(result.status, 'CANCELLED')
  assert.ok(result.cancelledAt && result.cancelReason)
  return result
}
const board = (who = desk) => get(who, '/board')
const ids = async (who) => (await get(who, '/orders')).map((o) => o.id).sort()
async function save(fields) {
  const { version } = (await board()).settings
  assert(Number.isInteger(version))
  const saved = await get(desk, '/settings', { ...fields, version }, 'PUT')
  assert.equal(saved.version, version + 1)
  const { version: _version, ...updated } = saved
  return updated
}
const defaults = {
  checkIn: '14:00',
  checkOut: '12:00',
  hold: '18:00',
  cutoff: '12:00',
  lateHours: 2,
}
async function configured(t) {
  const { version, ...original } = (await board()).settings
  assert(Number.isInteger(version))
  t.after(async () => assert.deepEqual(await save(original), original))
  assert.deepEqual(await save(defaults), defaults)
}

before(async () => {
  assert.equal(process.env.QA_SAMPLE_DB, '1', '仅限独立空白样例库，详见 qa/api/README.md')
  assert.ok(/^\d{1,5}$/.test(port) && +port > 0 && +port <= 65535)
  today = (await get(null, '/meta')).now.slice(0, 10)
  for (let i = 1; i <= 5; i++) guests.push(await login('guest' + i, 'GUEST'))
  for (let i = 1; i <= 3; i++) desks.push(await login('desk' + i, 'STAFF'))
  assert.equal(new Set(desks.map((d) => d.user.hotelId)).size, 3)
  const hotels = await search(null, 25, 27)
  assert.equal(hotels.length, 3)
  hotel = hotels.find((h) => h.types.some((r) => r.available >= 2))
  desk = desks.find((d) => d.user.hotelId === hotel.id)
  second = desks.find((d) => d.user.hotelId !== hotel.id)
  type = hotel.types.filter((r) => r.available >= 2).sort((a, b) => a.available - b.available)[0]
  assert.equal(desk.user.hotelName, hotel.name)
})

test('AC04/15 X01 X02 登录、退出与角色隔离', async () => {
  for (const [role, password] of [
    ['STAFF', 'Stay2026!'],
    ['GUEST', 'wrong'],
  ])
    await reject(null, '/login', { username: 'guest1', role, password })
  await reject(null, '/orders')
  await reject(guests[0], '/board')
  await reject(guests[0], '/settings', defaults, 'PUT')
  for (const d of desks) {
    const b = await board(d)
    assert.equal(b.hotelId, d.user.hotelId)
    assert.ok([...b.orders, ...(await get(d, '/orders'))].every((o) => o.hotelId === b.hotelId))
  }
  for (const [actor, other] of [
    [guests[0], desk],
    [desk, guests[0]],
  ]) {
    assert.equal((await get(actor, '/logout', {})).ok, true)
    await reject(actor, '/me')
    await reject(actor, '/orders')
    assert.deepEqual(await get(other, '/me'), other.user)
    Object.assign(actor, await login(actor.user.username, actor.user.role))
  }
})

test('AC01 G02 G03 B02 游客条件交集、空结果、日期边界', async () => {
  const query = { city: hotel.city, q: hotel.name.slice(-2) }
  const all = await search(null, 25, 27)
  assert.deepEqual(
    (await search(null, 25, 27, query)).map((h) => h.id).sort(),
    all
      .filter((h) => h.city === query.city && h.name.includes(query.q))
      .map((h) => h.id)
      .sort(),
  )
  assert.deepEqual(
    await search(null, 25, 27, { ...query, city: all.find((h) => h.city !== hotel.city).city }),
    [],
  )
  assert.deepEqual(await search(null, 25, 27, { q: '不存在的酒店QA' }), [])
  for (const [a, b] of [
    [-1, 1],
    [1, 1],
    [2, 1],
  ])
    await reject(null, '/hotels?start=' + day(a) + '&end=' + day(b))
})

test('AC02/03/04/06/10/12/22 B01 B05 B06 B10 X02 代订归属、拒绝副作用、跨店查单', async () => {
  const owner = guests[4],
    visitor = guests[3]
  const h = await quote(owner, 25, 27, true)
  const r = h.types.find((x) => x.price === 459 && x.available) ?? room(h)
  const p = payload(owner, h, 25, 27, visitor, r)
  const beforeIds = await ids(desk)
  for (const patch of [
    { guestName: '   ' },
    { guestPhone: '123' },
    { price: r.price - 1 },
    { holdUntil: at(28, '12:00') },
    { deadline: at(29, '12:00') },
    { start: day(-1) },
  ])
    await reject(owner, '/orders', { ...p, ...patch, requestId: randomUUID() })
  await reject(null, '/orders', p)
  await reject(desk, '/orders', p)
  const self = payload(owner, await quote(owner, 25, 27), 25, 27)
  await reject(owner, '/orders', {
    ...self,
    guestName: visitor.user.name,
    guestPhone: visitor.user.phone,
  })
  assert.deepEqual(await ids(desk), beforeIds)
  const o = await book(owner, p)
  for (const [key, value] of Object.entries({
    ...h.terms,
    hotelId: h.id,
    typeId: r.id,
    price: r.price,
    total: 2 * r.price,
    start: p.start,
    end: p.end,
    other: true,
    status: 'RESERVED',
    waiting: false,
    bookerName: owner.user.name,
    bookerPhone: owner.user.phone,
    guestName: p.guestName,
    guestPhone: p.guestPhone,
  }))
    assert.equal(o[key], value, key)
  assert.equal(o.level, '门店标准')
  assert.ok(o.reason.trim())
  const url = path(o)
  const assigned = await get(desk, url)
  assert.ok((await board()).rooms.some((x) => x.roomNo === assigned.roomNo && x.typeId === r.id))
  const check = { verified: true, roomNo: assigned.roomNo, guestName: o.guestName }
  for (const who of [second, visitor, null]) {
    for (const suffix of ['', '/rooms', '/cancel', '/extend', '/check-in']) {
      const body = { '/cancel': reason, '/extend': { holdUntil: o.deadline }, '/check-in': check }[
        suffix
      ]
      const error = await reject(who, url + suffix, body)
      assert.deepEqual(Object.keys(error), ['message'])
      for (const value of [o.id, o.bookerPhone, o.guestPhone, o.guestName])
        assert.ok(!error.message.includes(value))
    }
    if (who) assert.ok(!(await ids(who)).includes(o.id))
  }
  await reject(desk, url + '/cancel', { intent: 'NO_ARRIVAL', reason: '超保留未到店' })
  await reject(desk, url + '/check-in', check)
  await reject(desk, url + '/wait', { ...check, reason: '无房' })
  assert.deepEqual(await get(desk, url), assigned)
  assert.deepEqual(privateOrder(await get(owner, url)), o)
  const remaining = async () => room(await quote(owner, 25, 27, true), r.id).available
  assert.equal(await remaining(), r.available - 1)
  const h2 = await quote(owner, 25, 27, false, second.user.hotelId)
  const another = await book(
    owner,
    payload(
      owner,
      h2,
      25,
      27,
      owner,
      h2.types.find((x) => x.available),
    ),
  )
  const list = (await get(owner, '/orders')).map(privateOrder)
  for (const item of [o, another])
    assert.ok(list.some((x) => x.id === item.id && x.hotelId === item.hotelId))
  assert.ok(!(await ids(desk)).includes(another.id))
  await cancel(owner, another)
  const cancelled = await cancel(owner, o)
  await reject(owner, url + '/cancel', reason)
  await reject(desk, url + '/extend', { holdUntil: o.deadline })
  assert.deepEqual(await get(owner, url), cancelled)
  assert.equal(await remaining(), r.available)
})

test('AC13 X05 重复提交、重试和两个账户竞争最后一间', async () => {
  const [a, b] = guests
  const h = await quote(a, 30, 32)
  const n = room(h).available
  assert.ok(n >= 2)
  const initial = await ids(desk)
  const p = payload(a, h, 30, 32)
  const send = (actor, p) => request(actor, '/orders', p)
  const dup = await Promise.all([send(a, p), send(a, p)])
  const first = privateOrder(success(dup.find((x) => x.ok) ?? dup[0]))
  for (const r of dup) if (r.ok) assert.equal(privateOrder(r.data).id, first.id)
  assert.equal((await book(a, p)).id, first.id)
  const orders = [[a, first]]
  while (orders.length < n - 1) orders.push([a, await book(a, payload(a, h, 30, 32))])
  const left = async (actor) => room(await quote(actor, 30, 32)).available
  assert.equal(await left(a), 1)
  const hb = await quote(b, 30, 32)
  assert.equal(room(hb).available, 1)
  const results = await Promise.all([
    send(a, payload(a, h, 30, 32)),
    send(b, payload(b, hb, 30, 32)),
  ])
  assert.equal(results.filter((x) => x.ok).length, 1)
  const win = results.findIndex((x) => x.ok)
  orders.push([[a, b][win], privateOrder(results[win].data)])
  const created = (await get(desk, '/orders')).filter((x) => !initial.includes(x.id))
  assert.deepEqual(created.map((x) => x.id).sort(), orders.map(([, o]) => o.id).sort())
  assert.ok(created.every((x) => x.status === 'RESERVED' && x.roomNo))
  assert.equal(new Set(created.map((x) => x.roomNo)).size, n)
  assert.equal(await left(a), 0)
  assert.equal((await book(a, p)).id, first.id)
  for (const [actor, o] of orders) await cancel(actor, o)
  assert.equal(await left(a), n)
})

test('AC05/06 B02 B08 B09 交错预排，逐夜余量不能拼接', async (t) => {
  await configured(t)
  const a = guests[0]
  const original = await board()
  assert.deepEqual(
    original.days,
    Array.from({ length: 7 }, (_, i) => day(i)),
  )
  const h = await quote(a, 3, 6)
  const candidate = h.types.find(
    (x) =>
      x.available >= 2 && x.available === original.rooms.filter((y) => y.typeId === x.id).length,
  )
  assert.ok(candidate, '第3～5天需有至少两间全空的同型房')
  const { id, available: n } = candidate
  const stale = payload(a, h, 3, 6, a, candidate)
  async function fill(i) {
    const q = await quote(a, i, i + 1)
    assert.equal(room(q, id).available, n)
    const byRoom = new Map()
    for (let k = 0; k < n; k++) {
      const o = await book(a, payload(a, q, i, i + 1, a, room(q, id)))
      byRoom.set((await get(desk, path(o))).roomNo, o)
    }
    assert.equal(byRoom.size, n)
    return byRoom
  }
  const first = await fill(3),
    last = await fill(5)
  const numbers = [...first.keys()]
  await cancel(a, first.get(numbers[0]))
  await cancel(a, last.get(numbers[1]))
  const snapshot = await board()
  assert.deepEqual(
    snapshot.rooms,
    snapshot.rooms.map((x) => original.rooms.find((y) => y.roomNo === x.roomNo)),
  )
  for (const [i, count] of [
    [3, 1],
    [4, n],
    [5, 1],
  ]) {
    const rows = snapshot.daily.filter((x) => x.typeId === id && x.date === day(i))
    assert.equal(rows.length, 1)
    assert.equal(rows[0].unassigned, count)
    assert.equal(rows[0].available, count)
    assert.equal(room(await quote(null, i, i + 1), id).available, count)
  }
  assert.equal(room(await quote(a, 3, 6), id).available, 0)
  const beforeIds = await ids(desk)
  await reject(a, '/orders', stale)
  assert.deepEqual(await ids(desk), beforeIds)
  await cancel(a, last.get(numbers[0]))
  assert.equal(room(await quote(a, 3, 6), id).available, 1)
  for (const [no, o] of first) if (no !== numbers[0]) await cancel(a, o)
  for (const [no, o] of last) if (!numbers.slice(0, 2).includes(no)) await cancel(a, o)
  assert.equal(room(await quote(a, 3, 6), id).available, n)
})

test('AC09/11/20/21/22 H04 B04 B05 B10 五档权益、延期、配置快照与旧报价', async (t) => {
  await configured(t)
  const otherSettings = (await board(second)).settings
  const current = (await board()).settings
  for (const patch of [{ hold: '14:00' }, { lateHours: 0 }, { checkOut: '25:00' }]) {
    await reject(desk, '/settings', { ...current, ...patch }, 'PUT')
    assert.deepEqual((await board()).settings, current)
  }
  const levels = [
    ['星', 18, 12],
    ['银', 19, 13],
    ['玫瑰金', 19, 13],
    ['金', 20, 14],
    ['铂金', 20, 14],
  ]
  for (const [i, [level, hold, out]] of levels.entries()) {
    const actor = guests[i]
    assert.equal(actor.user.level, level)
    const q = await quote(actor, 40, 42)
    const o = await book(actor, payload(actor, q, 40, 42))
    assert.equal(o.level, level)
    assert.equal(o.checkInAt, at(40, '14:00'))
    assert.equal(o.holdUntil, at(40, hold + ':00'))
    assert.equal(o.checkOutAt, at(42, out + ':00'))
    assert.equal(o.deadline, at(41, '12:00'))
    await cancel(actor, o)
  }
  const a = guests[0]
  const q = await quote(a, 45, 46)
  const old = await book(a, payload(a, q, 45, 46))
  const stale = payload(a, q, 45, 46)
  const changed = {
    ...defaults,
    hold: '19:00',
    checkOut: '15:00',
    checkIn: '10:00',
    cutoff: '11:00',
  }
  assert.deepEqual(await save(changed), changed)
  assert.deepEqual((await board(second)).settings, otherSettings)
  assert.deepEqual(await get(a, path(old)), old)
  const beforeIds = await ids(desk)
  await reject(a, '/orders', stale)
  assert.deepEqual(await ids(desk), beforeIds)
  const fresh = await quote(a, 45, 46)
  assert.equal(fresh.terms.holdUntil, at(45, '19:00'))
  assert.equal(fresh.terms.checkInAt, at(45, '10:00'))
  assert.equal(fresh.terms.deadline, at(46, '11:00'))
  assert.equal((await quote(guests[4], 45, 46)).terms.checkOutAt, at(46, '15:00'))
  const newer = await book(a, payload(a, fresh, 45, 46))
  assert.equal(newer.holdUntil, fresh.terms.holdUntil)
  const extend = path(old) + '/extend'
  const assigned = await get(desk, path(old))
  const later = at(46, '02:00')
  assert.equal((await get(desk, extend, { holdUntil: later })).roomNo, assigned.roomNo)
  for (const holdUntil of [later, old.holdUntil, at(46, '12:01')])
    await reject(desk, extend, { holdUntil })
  assert.deepEqual(await get(a, path(old)), { ...old, holdUntil: later })
  await cancel(a, old)
  await cancel(a, newer)
})

test('AC23/22 B02 B10 相邻退入同刻，双向排除，代订恢复可售', async (t) => {
  await configured(t)
  const [star, , , , platinum] = guests
  for (const reverse of [false, true]) {
    const d = reverse ? 55 : 50
    const actor = reverse ? star : platinum
    const i = reverse ? d + 1 : d
    const j = reverse ? d : d + 1
    const other = reverse ? platinum : star
    const h = await quote(actor, i, i + 1)
    const initial = await quote(other, j, j + 1)
    const n = room(h).available
    assert.ok(n >= 2)
    const orders = []
    for (let k = 0; k < n; k++) {
      orders.push(await book(actor, payload(actor, h, i, i + 1)))
      assert.equal(room(await quote(other, j, j + 1)).available, n - k - 1)
      if (k === 0) {
        const probe = await book(other, payload(other, initial, j, j + 1))
        assert.notEqual(
          (await get(desk, path(probe))).roomNo,
          (await get(desk, path(orders[0]))).roomNo,
        )
        await cancel(other, probe)
      }
    }
    await reject(other, '/orders', payload(other, initial, j, j + 1))
    if (reverse) {
      const base = await quote(platinum, j, j + 1, true)
      assert.equal(room(base).available, n)
      const o = await book(platinum, payload(platinum, base, j, j + 1, guests[3]))
      assert.equal(o.checkOutAt, at(j + 1, '12:00'))
      await cancel(platinum, o)
    }
    for (const o of orders) await cancel(actor, o)
  }
})

test('AC01 G02 B02 最低价房型售罄、整店售罄与恢复', async () => {
  const a = guests[0]
  const q = await quote(a, 60, 62)
  const sorted = [...q.types].sort((x, y) => x.price - y.price)
  const orders = []
  for (const [i, r] of sorted.entries()) {
    assert.ok(r.available > 0)
    for (let k = 0; k < r.available; k++) orders.push(await book(a, payload(a, q, 60, 62, a, r)))
    const current = await quote(null, 60, 62)
    assert.equal(room(current, r.id).available, 0)
    const prices = current.types.filter((x) => x.available > 0).map((x) => x.price)
    if (i + 1 < sorted.length) assert.equal(Math.min(...prices), sorted[i + 1].price)
    else assert.deepEqual(prices, [])
    await reject(a, '/orders', payload(a, q, 60, 62, a, r))
  }
  for (const o of orders) await cancel(a, o)
  const restored = await quote(a, 60, 62)
  for (const r of sorted) assert.equal(room(restored, r.id).available, r.available)
})

test('AC13 按请求找回仅限预订人，重放不多占库存', async () => {
  const [owner, other] = guests
  const h = await quote(owner, 65, 67)
  const p = payload(owner, h, 65, 67)
  const lookup = '/orders/by-request/' + p.requestId
  assert.equal((await request(owner, lookup)).status, 404)
  const original = await book(owner, p)
  assert.equal((await request(other, lookup)).status, 404)
  await reject(desk, lookup)
  assert.deepEqual(privateOrder(await get(owner, lookup)), original)
  assert.deepEqual(await book(owner, p), original)
  assert.equal(room(await quote(owner, 65, 67)).available, room(h).available - 1)
  const after = await cancel(owner, original)
  assert.deepEqual(await get(owner, lookup), after)
})

test('AC11 门店设置拒绝无版本、旧版本，同版本并发只接受一方', async (t) => {
  const initial = (await board()).settings
  const elsewhere = (await board(second)).settings
  const { version, ...original } = initial
  assert(Number.isInteger(version))
  assert.equal((await quote(guests[0], 70, 71)).settings.version, version)
  t.after(async () => assert.deepEqual(await save(original), original))
  await reject(desk, '/settings', original, 'PUT')
  const replies = await Promise.all(
    [{ hold: '19:00' }, { checkOut: '13:00' }].map((patch) =>
      request(desk, '/settings', { ...initial, ...patch }, 'PUT'),
    ),
  )
  assert.deepEqual(replies.map((r) => r.status).sort(), [200, 409])
  const saved = replies.find((r) => r.ok).data
  assert.equal(saved.version, version + 1)
  assert.equal((await request(desk, '/settings', initial, 'PUT')).status, 409)
  assert.deepEqual((await board()).settings, saved)
  assert.deepEqual((await board(second)).settings, elsewhere)
})
