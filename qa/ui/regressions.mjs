// Exercise failures in real browser tabs. All data lives in this run's private H2 process.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { chromium } from 'playwright'
import { withSampleServer } from '../server.mjs'

const button = (page, name) => page.getByRole('button', { name, exact: true })
const click = (page, name) => button(page, name).click()
const submitted = (r) => r.url().endsWith('/api/orders') && r.request().method() === 'POST'

await withSampleServer(async (base) => {
  const browser = await chromium.launch({
    channel: process.env.BROWSER_CHANNEL || 'chrome',
    headless: true,
  })
  const scenario = (title, run) =>
    test(title, async () => {
      const ctx = await browser.newContext({
        viewport: { width: 390, height: 844 },
        timezoneId: 'Asia/Shanghai',
        locale: 'zh-CN',
      })
      ctx.setDefaultTimeout(6000)
      const page = await ctx.newPage()
      try {
        await run(page, ctx)
      } finally {
        await ctx.close()
      }
    })
  async function booking(page, level = '星会员') {
    await page.goto(base + '/#/book/1/1-1')
    await click(page, level)
    await click(page, '登录并继续预订')
    await button(page, '提交订单').waitFor()
  }
  try {
    await scenario(
      'AC13 服务器已成交但响应丢失，刷新后找回同一笔订单，不再发送下单请求',
      async (page) => {
        await booking(page)
        let original,
          count = 0
        await page.route('**/api/orders', async (route) => {
          if (route.request().method() !== 'POST') return route.continue()
          count++
          const res = await route.fetch()
          assert.equal(res.status(), 200)
          original = await res.json()
          await route.abort()
        })
        await click(page, '提交订单')
        await button(page, '重试原订单').waitFor()
        await page.reload()
        await page.waitForURL('**/#/orders/' + original.id)
        await page.getByText(original.id, { exact: true }).waitFor()
        assert.equal(count, 1)
        assert.equal(await button(page, '提交订单').count(), 0)
      },
    )
    await scenario(
      'AC13 请求未送达，离开页面再返回仍复用同一编号，待核实状态不保存姓名和手机',
      async (page) => {
        await booking(page)
        await click(page, '为他人预订')
        const fill = async () => {
          await page.getByPlaceholder('实际入住人姓名').fill('李四')
          await page.getByPlaceholder('入住人手机号').fill('13800000002')
        }
        await fill()
        const keys = []
        await page.route('**/api/orders', async (route) => {
          if (route.request().method() !== 'POST') return route.continue()
          keys.push(route.request().postDataJSON().requestId)
          return keys.length === 1 ? route.abort() : route.continue()
        })
        await click(page, '提交订单')
        await button(page, '重试原订单').waitFor()
        const saved = await page.evaluate(() => JSON.stringify(sessionStorage))
        assert(!saved.includes('李四') && !saved.includes('13800000002'))
        await page.goto(base + '/#/orders')
        await page.getByText('我的订单', { exact: true }).waitFor()
        await page.goBack()
        await page.getByText(/尚未查到原订单/).waitFor()
        await fill()
        const response = page.waitForResponse(submitted)
        await click(page, '提交订单')
        assert((await response).ok())
        assert.equal(keys.length, 2)
        assert.equal(keys[0], keys[1])
        await page.waitForURL('**/#/orders/*')
      },
    )
    await scenario('AC22 铂金本人 0 间，为金会员代订可售 4 间且按门店标准成交', async (page, ctx) => {
      const api = ctx.request
      const login = await (
        await api.post(base + '/api/login', {
          data: { username: 'guest1', password: 'Stay2026!', role: 'GUEST' },
        })
      ).json()
      const headers = { Authorization: 'Bearer ' + login.token }
      const { user: recipient } = await (
        await api.post(base + '/api/login', {
          data: { username: 'guest4', password: 'Stay2026!', role: 'GUEST' },
        })
      ).json()
      assert.equal(recipient.level, '金')
      const now = (await (await api.get(base + '/api/meta')).json()).now
      const day = (i) =>
        new Date(Date.parse(now.slice(0, 10)) + i * 86400000).toISOString().slice(0, 10)
      const start = day(1),
        end = day(2)
      const hotel = (
        await (
          await api.get(base + '/api/hotels?start=' + start + '&end=' + end, { headers })
        ).json()
      ).find((h) => h.id === '1')
      const t = hotel.types.find((x) => x.id === '1-2')
      assert.equal(t.available, 4)
      for (let i = 0; i < 4; i++) {
        const res = await api.post(base + '/api/orders', {
          headers,
          data: {
            start,
            end,
            other: false,
            typeId: t.id,
            price: t.price,
            guestName: login.user.name,
            guestPhone: login.user.phone,
            requestId: crypto.randomUUID(),
            checkInAt: hotel.terms.checkInAt,
            checkOutAt: hotel.terms.checkOutAt,
            holdUntil: hotel.terms.holdUntil,
            deadline: hotel.terms.deadline,
          },
        })
        assert.equal(res.status(), 200)
      }
      await page.goto(base + '/#/login')
      await click(page, '铂金会员')
      await click(page, '登录')
      await page.waitForURL('**/#/me')
      await page.goto(base + '/#/hotel/1')
      const suite = page.locator('section.room').filter({ hasText: '景观套房' })
      await page.getByText('本人入住，按会员与门店较晚时间', { exact: true }).waitFor()
      await page.getByText(day(1) + ' 14:00 前', { exact: true }).waitFor()
      await button(suite, '售罄').waitFor()
      assert(await button(suite, '售罄').isDisabled())
      await click(page, '为他人预订')
      await suite.getByText('全程可订 4 间').waitFor()
      await click(suite, '预订')
      await page.getByText('为他人预订，采用门店标准', { exact: true }).waitFor()
      await page.getByText(day(1) + ' 12:00 前', { exact: true }).waitFor()
      await click(page, '本人入住')
      await page.getByText('全程可订 0 间', { exact: true }).waitFor()
      assert(await button(page, '提交订单').isDisabled())
      assert.equal(await page.getByPlaceholder('实际入住人姓名').count(), 0)
      assert.equal(await page.getByPlaceholder('入住人手机号').count(), 0)
      await click(page, '为他人预订')
      await page.getByText('全程可订 4 间', { exact: true }).waitFor()
      await page.getByPlaceholder('实际入住人姓名').fill(recipient.name)
      await page.getByPlaceholder('入住人手机号').fill(recipient.phone)
      const done = page.waitForResponse(submitted)
      await click(page, '提交订单')
      const order = await (await done).json()
      assert.equal(order.status, 'RESERVED')
      assert.equal(order.other, true)
      assert.equal(order.guestName, recipient.name)
      assert.equal(order.guestPhone, recipient.phone)
      assert.equal(order.level, '门店标准')
      assert.equal(order.reason, '为他人预订，采用门店标准')
      assert.equal(order.checkOutAt, day(1) + 'T12:00:00')
      assert(!('roomNo' in order))
    })
    await scenario('AC12 迟到取消只向住客展示公开原因，前台可查原备注', async (page, ctx) => {
      const front = await ctx.newPage()
      await front.setViewportSize({ width: 1280, height: 900 })
      await front.goto(base + '/#/admin')
      const loaded = front.waitForResponse('**/api/board')
      await click(front, '进入工作台')
      const board = await (await loaded).json()
      const late = board.orders.find(
        (o) => o.status === 'RESERVED' && o.roomNo === '401' && o.overdue,
      )
      assert(late, '需使用新建的 401 超保留样例')
      await page.goto(base + '/#/orders/' + late.id)
      await click(page, '星会员')
      await click(page, '登录')
      await page.getByText(late.id, { exact: true }).waitFor()
      await click(front, '订单管理')
      await front.locator('tr').filter({ hasText: late.id }).click()
      await click(front, '取消订单')
      const note = '401 房已超保留，电话未接通'
      await front.locator('dialog form input').fill(note)
      const request = front.waitForResponse('**/api/orders/' + late.id + '/cancel')
      await click(front, '确认取消订单')
      const response = await request,
        time = Date.now()
      assert.equal(response.request().postDataJSON().intent, 'NO_ARRIVAL')
      assert.equal((await response.json()).cancelReason, note)
      await page.getByText('已取消', { exact: true }).waitFor({ timeout: 5000 })
      assert(Date.now() - time <= 5000)
      assert(await page.getByText(/取消原因.*超保留未到店/).isVisible())
      assert(!(await page.locator('body').innerText()).includes('电话未接通'))
      await front.locator('tr').filter({ hasText: late.id }).click()
      await front.locator('dialog').getByText(new RegExp(note)).waitFor()
    })
    await scenario('AC11 两个工作台同时改规则，陈旧请求不得撤回已保存的设置', async (a, ctx) => {
      const b = await ctx.newPage()
      for (const p of [a, b]) {
        await p.setViewportSize({ width: 1280, height: 900 })
        await p.goto(base + '/#/admin')
        if (p === a) await click(a, '进入工作台')
        await click(p, '业务设置')
      }
      const inputs = (p) => p.locator('input[type=time]')
      await inputs(a).nth(2).fill('19:00')
      await inputs(b).nth(1).fill('13:00')
      let release
      const blocked = new Promise((resolve) => (release = resolve))
      await b.route('**/api/settings', async (route) => {
        await blocked
        await route.continue()
      })
      const sent = b.waitForRequest('**/api/settings'),
        second = b.waitForResponse('**/api/settings')
      await click(b, '保存设置')
      await sent
      try {
        const first = a.waitForResponse('**/api/settings')
        await click(a, '保存设置')
        assert.equal((await first).status(), 200)
      } finally {
        release()
      }
      assert.equal((await second).status(), 409)
      await b
        .getByText(/设置已被其他人修改/)
        .first()
        .waitFor()
      assert.equal(await inputs(b).nth(1).inputValue(), '13:00')
      await click(b, '重新载入')
      assert.equal(await inputs(b).nth(2).inputValue(), '19:00')
      assert.equal(await inputs(b).nth(1).inputValue(), '12:00')
    })
  } finally {
    await browser.close()
  }
})
