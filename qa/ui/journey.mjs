// Real Chromium against a freshly seeded, isolated H2 database. No shared server is modified.
import assert from 'node:assert/strict'
import { mkdirSync } from 'node:fs'
import { chromium } from 'playwright'
import { withSampleServer } from '../server.mjs'

await withSampleServer(async (base) => {
  let browser
  const errors = []
  const output = 'qa/ui/test-results'
  mkdirSync(output, { recursive: true })
  async function shot(page, name) {
    await page.evaluate(async () => {
      await document.fonts.ready
      await Promise.all([...document.images].map((i) => i.decode()))
    })
    assert(
      await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1),
      name + ' overflows',
    )
    await page.screenshot({
      path: output + '/' + name + '.png',
      animations: 'disabled',
      fullPage: page.viewportSize().width >= 1024,
    })
  }
  const button = (page, name) => page.getByRole('button', { name, exact: true })
  const click = (page, name) => button(page, name).click()
  const visible = (locator, timeout = 6000) => locator.waitFor({ state: 'visible', timeout })
  async function measure(label, start, locator) {
    await visible(locator, 5000)
    const elapsed = Date.now() - start
    console.log(label, elapsed, 'ms')
    assert(elapsed <= 5000, label + ' exceeded 5s')
  }
  try {
    browser = await chromium.launch({
      channel: process.env.BROWSER_CHANNEL || 'chrome',
      headless: true,
    })
    const context = await browser.newContext({
      viewport: { width: 1440, height: 950 },
      locale: 'zh-CN',
      timezoneId: 'Asia/Shanghai',
    })
    context.setDefaultTimeout(8000)
    const guest = await context.newPage(),
      desk = await context.newPage()
    for (const p of [guest, desk]) p.on('pageerror', (e) => errors.push(e.message))
    const boardLoad = desk.waitForResponse((r) => r.url().endsWith('/api/board') && r.ok())
    await desk.goto(base + '/#/admin')
    await click(desk, '外滩里')
    await click(desk, '进入工作台')
    const board = await (await boardLoad).json()
    const room = desk.locator('.rooms button').filter({ hasText: '301' })
    await visible(room)
    await shot(desk, 'desk')
    await click(desk, '七天日历')
    await visible(desk.locator('table').first())
    await shot(desk, 'calendar')
    await click(desk, '订单管理')
    await guest.goto(base)
    const hotel = guest.locator('a.hotel').filter({ hasText: '外滩里' })
    await visible(hotel)
    await shot(guest, 'home')
    await guest.setViewportSize({ width: 390, height: 844 })
    await shot(guest, 'mobile')
    await click(guest, '搜索酒店')
    await guest.waitForURL('**/#/search')
    await hotel.click()
    await visible(button(guest, '预订').first())
    await shot(guest, 'rooms')
    await guest.locator('section.room').filter({ hasText: '景观套房' }).getByRole('button').click()
    await click(guest, '星会员')
    await click(guest, '登录并继续预订')
    await visible(guest.getByText('取消须知', { exact: true }))
    const orderReq = guest.waitForResponse(
      (r) => r.url().endsWith('/api/orders') && r.request().method() === 'POST',
    )
    await click(guest, '提交订单')
    const orderRes = await orderReq,
      bookedAt = Date.now(),
      order = await orderRes.json()
    assert(orderRes.ok(), JSON.stringify(order))
    assert(!('roomNo' in order))
    const row = (id) => desk.locator('tr').filter({ hasText: id })
    await measure('New reservation -> desk', bookedAt, row(order.id))
    await visible(guest.getByText(order.id, { exact: true }))
    await shot(guest, 'booking')
    const canArrive = board.now >= order.checkInAt
    let check = order
    if (!canArrive) {
      await click(guest, '取消订单')
      const mark = Date.now()
      await click(guest, '确认取消')
      await measure(
        'Cancellation -> desk',
        mark,
        row(order.id).getByText('已取消', { exact: true }),
      )
      check = board.orders.find(
        (o) =>
          o.roomNo === '401' &&
          o.status === 'RESERVED' &&
          o.checkInAt <= board.now &&
          o.deadline > board.now,
      )
      assert(check, 'Missing eligible overnight sample')
      await guest.goto(base + '/#/orders/' + check.id)
      await visible(guest.getByText(check.id, { exact: true }))
    }
    await row(check.id).click()
    await click(desk, '办理入住')
    await desk.getByPlaceholder('输入虚构姓名核对').fill(check.guestName)
    await desk.getByRole('checkbox').check()
    await visible(desk.locator('dialog select'))
    await desk.locator('dialog select').selectOption({ index: 1 })
    await shot(desk, 'check-in')
    const checkReq = desk.waitForResponse(
      (r) => r.url().endsWith('/check-in') && r.request().method() === 'POST',
    )
    await click(desk, '确认办理入住')
    const checkRes = await checkReq,
      checkedAt = Date.now()
    assert(checkRes.ok(), await checkRes.text())
    await measure('Check-in -> guest', checkedAt, guest.getByText('已入住', { exact: true }))
    await shot(guest, 'checked-in')
    const due = board.orders.find((o) => o.roomNo === '301' && o.status === 'CHECKED_IN')
    assert(due)
    const duePage = await context.newPage()
    duePage.on('pageerror', (e) => errors.push(e.message))
    await duePage.goto(base + '/#/orders/' + due.id)
    await visible(duePage.getByText('已入住', { exact: true }))
    await row(due.id).click()
    await click(desk, '办理退房')
    const checkoutReq = desk.waitForResponse(
      (r) => r.url().endsWith('/check-out') && r.request().method() === 'POST',
    )
    await click(desk, '确认办理退房')
    const checkoutRes = await checkoutReq,
      departedAt = Date.now()
    assert(checkoutRes.ok(), await checkoutRes.text())
    await measure('Checkout -> guest', departedAt, duePage.getByText('已完成', { exact: true }))
    await duePage.close()
    await desk.locator('dialog').waitFor({ state: 'hidden' })
    await click(desk, '房态管理')
    await click(desk, '当前房态')
    await visible(room.getByText('待清洁', { exact: true }))
    await shot(desk, 'cleaning')
    await room.click()
    await click(desk, '清洁完成')
    await click(desk, '确认清洁完成')
    await visible(room.getByText('空净', { exact: true }))
    await click(desk, '订单管理')
    await guest.goto(base + '/#/book/1/1-2')
    await click(guest, '为他人预订')
    await guest.getByPlaceholder('实际入住人姓名').fill('李四')
    await guest.getByPlaceholder('入住人手机号').fill('13800000002')
    await visible(guest.getByText('为他人预订，采用门店标准', { exact: true }))
    const proxyReq = guest.waitForResponse(
      (r) => r.url().endsWith('/api/orders') && r.request().method() === 'POST',
    )
    await click(guest, '提交订单')
    const proxyRes = await proxyReq,
      proxyAt = Date.now(),
      proxy = await proxyRes.json()
    assert(proxyRes.ok(), JSON.stringify(proxy))
    assert.equal(proxy.guestName, '李四')
    await measure('Proxy booking -> desk', proxyAt, row(proxy.id))
    await desk.getByPlaceholder('订单号、双方姓名或手机号').fill('李四')
    await visible(row(proxy.id))
    await click(guest, '取消订单')
    const cancelReq = guest.waitForResponse(
      (r) => r.url().endsWith('/cancel') && r.request().method() === 'POST',
    )
    await click(guest, '确认取消')
    const cancelRes = await cancelReq,
      cancelAt = Date.now()
    assert(cancelRes.ok(), await cancelRes.text())
    await measure(
      'Proxy cancellation -> desk',
      cancelAt,
      row(proxy.id).getByText('已取消', { exact: true }),
    )
    assert.equal(await desk.getByPlaceholder('订单号、双方姓名或手机号').inputValue(), '李四')
    await guest.goto(base + '/#/orders/' + check.id)
    await visible(guest.getByText(check.id, { exact: true }))
    await click(desk, '退出')
    await visible(button(desk, '进入工作台'))
    await guest.reload()
    await visible(guest.getByText(check.id, { exact: true }))
    assert.deepEqual(errors, [])
    console.log(
      'PASS: reservation, desk handoff, check-in, due checkout, cleaning, independent sessions',
    )
  } catch (error) {
    console.error(errors)
    for (const p of browser?.contexts()[0]?.pages() || []) {
      console.error((await p.locator('body').innerText()).slice(-540))
    }
    throw error
  } finally {
    await browser?.close()
  }
})
