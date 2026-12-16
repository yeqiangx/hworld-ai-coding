<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  BedDouble,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  ClipboardList,
  House,
  MapPin,
  RefreshCw,
  Search,
  UserRound,
  ConciergeBell,
  ArrowRight,
  CalendarDays,
} from 'lucide-vue-next'
import Brand from '../Brand.vue'
import { guest, ApiError, type Booking, type Hotel, type Order, type Meta } from '../api'
import { receiptKey, reserveKey, readReceipt, clearReceipt } from './receipt'
import BookingMode from './BookingMode.vue'
import { add, md, week, nights } from './dates'
import { usePoll } from './poll'
import Calendar from './Calendar.vue'
import Orders from './Orders.vue'
import Sheet from './Sheet.vue'
import Terms from './Terms.vue'
import './guest.css'

const route = useRoute(),
  router = useRouter(),
  user = guest.user
const page = computed(() => route.path.split('/')[1] || 'home')
const id = computed(() => route.path.split('/')[2])
const login = computed(() => !user.value && ['login', 'book', 'orders'].includes(page.value))
const home = computed(() => page.value === 'home')
const nav = [
  ['/', '首页', House],
  ['/orders', '订单', ClipboardList],
  ['/me', '我的', UserRound],
] as const
const modal = ref(''),
  notice = ref(''),
  busy = ref(false)
const city = ref(''),
  q = ref(''),
  start = ref(''),
  end = ref(''),
  today = ref(''),
  cities = ref<string[]>([])
const count = computed(() => nights(start.value, end.value))
const other = ref(false),
  name = ref(''),
  phone = ref('')
const username = ref(''),
  password = ref('')
const levels = ['星', '银', '玫瑰金', '金', '铂金']
const tier = computed(() => levels.indexOf(user.value?.level || ''))
function fill(i: number) {
  username.value = 'guest' + i
  password.value = 'Stay2026!'
}
async function signIn() {
  if (busy.value) return
  busy.value = true
  try {
    await guest.login(username.value.trim(), password.value)
    password.value = username.value = notice.value = ''
    if (page.value === 'login') await router.replace('/me')
  } catch (e) {
    notice.value = (e as Error).message
  } finally {
    busy.value = false
  }
}
async function logout() {
  try {
    await guest.logout()
  } catch {
    notice.value = '本机已退出，服务端连接中断'
  }
}
watch(
  other,
  () => {
    notice.value = ''
  },
  { flush: 'sync' },
)
const meta = usePoll(
  () => (page.value === 'orders' ? '' : 'meta'),
  () => guest.get<Meta>('/meta'),
  (data) => {
    today.value = data.now.slice(0, 10)
    cities.value = data.cities
    if (!city.value) city.value = data.cities[0]
    if (!start.value || (home.value && start.value < today.value)) {
      start.value = today.value
      end.value = add(start.value, 1)
    }
  },
  () => {},
)
const hotels = ref<Hotel[]>([])
const hotel = computed(() => hotels.value.find((h) => h.id === id.value))
const room = computed(() => hotel.value?.types.find((t) => t.id === route.path.split('/')[3]))
const minPrice = (h: Hotel) =>
  Math.min(...h.types.filter((t) => t.available > 0).map((t) => t.price))
const dates = computed(() => md(start.value) + ' — ' + md(end.value) + ' · ' + count.value + ' 晚')
const results = computed(() => page.value === 'search')
const query = computed(() => {
  if (!end.value || login.value || !['home', 'search', 'hotel', 'book'].includes(page.value))
    return ''
  return new URLSearchParams({
    start: start.value,
    end: end.value,
    city: results.value ? city.value : '',
    q: results.value ? q.value.trim() : '',
    other: String(!!user.value && other.value),
  }).toString()
})
const revised = ref(false)
function quote(h?: Hotel) {
  return JSON.stringify([h?.terms, h?.types.find((t) => t.id === route.path.split('/')[3])?.price])
}
const { error, pending, refresh } = usePoll(
  () => (query.value ? route.path + '|' + user.value?.username + '|' + query.value : ''),
  () => guest.get<Hotel[]>('/hotels?' + query.value),
  (data) => {
    const previous = hotel.value
    hotels.value = data
    if (page.value === 'book' && previous && quote(previous) !== quote(hotel.value))
      revised.value = true
  },
  () => {
    hotels.value = []
    revised.value = false
  },
)
function choose(a: string, b: string) {
  start.value = a
  end.value = b
  modal.value = ''
}
function chooseCity(value: string) {
  city.value = value
  modal.value = ''
}
function search() {
  if (start.value < today.value || count.value < 1) {
    modal.value = 'dates'
    return
  }
  if (results.value) refresh()
  else router.push('/search')
}
const back = computed(() =>
  page.value === 'book'
    ? '/hotel/' + id.value
    : page.value === 'orders'
      ? '/orders'
      : page.value === 'hotel'
        ? '/search'
        : page.value === 'login'
          ? '/me'
          : '/',
)
const retry = ref<Booking>()
const recovery = ref<'checking' | 'offline' | 'storage'>()
const justBooked = ref('')
let attempt = 0
watch(user, () => {
  other.value = false
})
watch(
  [() => route.path, user],
  () => {
    attempt++
    justBooked.value = ''
    modal.value = notice.value = ''
    name.value = phone.value = ''
    retry.value = undefined
    recovery.value = undefined
    if (page.value === 'book' && user.value) void recover()
  },
  { immediate: true },
)

async function recover() {
  const owner = user.value
  if (!owner || page.value !== 'book') return
  const current = ++attempt
  const key = receiptKey(owner.username, route.path.split('/')[3])
  let saved
  try {
    saved = readReceipt(key)
  } catch {
    recovery.value = 'storage'
    return
  }
  if (!saved) {
    recovery.value = undefined
    return
  }
  recovery.value = 'checking'
  try {
    const order = await guest.get<Order>('/orders/by-request/' + saved.requestId)
    if (current !== attempt) return
    clearReceipt(key, saved.requestId)
    await router.replace('/orders/' + order.id)
  } catch (e) {
    if (current !== attempt) return
    if (!(e instanceof ApiError && e.status === 404)) {
      recovery.value = 'offline'
      return
    }
    // A delayed POST could still commit after this read. Keep its original key.
    if (!today.value || saved.start >= today.value) {
      start.value = saved.start
      end.value = saved.end
    }
    other.value = saved.other
    recovery.value = undefined
    notice.value = saved.other
      ? '尚未查到原订单，请重新填写入住人并核对后提交。'
      : '尚未查到原订单，请核对后提交。'
  }
}
async function submit() {
  const t = room.value,
    h = hotel.value,
    u = user.value
  if (!u || busy.value || recovery.value) return
  const current = attempt
  const key = receiptKey(u.username, route.path.split('/')[3])
  if (!retry.value) {
    if (!t?.available || !h || error.value) return
    if (other.value && (!name.value.trim() || !/^1[3-9]\d{9}$/.test(phone.value.trim()))) {
      notice.value = '请填写入住人姓名和有效的 11 位手机号'
      return
    }
    const { checkInAt, checkOutAt, holdUntil, deadline } = h.terms
    let requestId
    try {
      requestId = reserveKey(key, { start: start.value, end: end.value, other: other.value })
    } catch {
      recovery.value = 'storage'
      return
    }
    retry.value = {
      typeId: t.id,
      start: start.value,
      end: end.value,
      other: other.value,
      guestName: other.value ? name.value.trim() : u.name,
      guestPhone: other.value ? phone.value.trim() : u.phone,
      price: t.price,
      checkInAt,
      checkOutAt,
      holdUntil,
      deadline,
      requestId,
    }
  }
  busy.value = true
  const payload = retry.value
  try {
    const order = await guest.post<Order>('/orders', payload)
    if (current !== attempt || payload !== retry.value) return
    clearReceipt(key, payload.requestId)
    await router.replace('/orders/' + order.id)
    justBooked.value = order.id
  } catch (e) {
    if (current !== attempt || payload !== retry.value) return
    if (e instanceof ApiError && [400, 403, 404, 409].includes(e.status)) {
      retry.value = undefined
      if (e.status === 409) {
        await recover()
        if (page.value !== 'book' || recovery.value) return
      }
      clearReceipt(key, payload.requestId)
      notice.value = e.message
      await refresh()
    } else notice.value = '结果待核实，请重试原订单或前往我的订单查看。'
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <div class="guest" :class="{ booking: page === 'book' && !login }">
    <header>
      <div class="wrap row">
        <RouterLink to="/"><Brand /></RouterLink>
        <nav>
          <RouterLink
            v-for="[path, label, icon] in nav"
            :to="path"
            :class="{ chosen: route.path === path || (path === '/orders' && page === 'orders') }"
            ><component :is="icon" />{{ label }}</RouterLink
          >
        </nav>
        <a class="desk-link" href="/#/admin" target="_blank" rel="noopener"
          ><ConciergeBell />前台工作台<ArrowRight
        /></a>
      </div>
    </header>
    <main class="wrap" :class="{ narrow: login || ['me', 'orders', 'book'].includes(page) }">
      <div
        v-if="!['home', 'me'].includes(page) && (login || page !== 'orders' || id)"
        class="row toolbar"
      >
        <RouterLink :to="login && page === 'orders' ? '/' : back"><ChevronLeft />返回</RouterLink>
        <button v-if="query" @click="refresh"><RefreshCw />刷新</button>
      </div>
      <p v-if="(notice && page !== 'book') || (notice && login)" class="notice" role="status">
        {{ notice }}
      </p>
      <button v-if="meta.error.value && page !== 'orders'" class="notice" @click="meta.refresh">
        {{ meta.error.value }} · 重试
      </button>
      <form v-if="login" class="panel login" @submit.prevent="signIn">
        <h2>住客登录</h2>
        <p>选择体验账户，自动填入账号和密码</p>
        <div class="filters">
          <button
            type="button"
            v-for="(level, i) in levels"
            @click="fill(i + 1)"
            :class="{ active: username === 'guest' + (i + 1) }"
          >
            {{ level }}会员
          </button>
        </div>
        <label
          >账号<input
            v-model="username"
            required
            autocomplete="username"
            placeholder="请输入住客账号"
        /></label>
        <label
          >密码<input
            v-model="password"
            required
            type="password"
            autocomplete="current-password"
            placeholder="请输入密码"
        /></label>
        <button class="primary full" :disabled="busy">
          登录{{ page === 'book' ? '并继续预订' : '' }}
        </button>
      </form>
      <template v-else-if="page === 'me'">
        <section class="member">
          <UserRound />
          <h2>{{ user?.name || '欢迎来到栖序' }}</h2>
          <p v-if="user">
            {{ user.username }}　{{ user.phone.replace(/^(\d{3})\d{4}/, '$1****') }}　{{
              user.level
            }}会员
          </p>
          <RouterLink v-else class="outline" to="/login">住客登录</RouterLink>
        </section>
        <RouterLink class="panel row" to="/orders">我的订单<ChevronRight /></RouterLink>
        <section class="panel">
          <h3>本人入住权益</h3>
          <div class="line">会员等级 <span>保留至　 /　 退房至</span></div>
          <div class="line" v-for="(level, i) in levels" :class="{ gold: tier === i }">
            {{ level }}会员
            <b
              >{{ i === 0 ? 18 : i < 3 ? 19 : 20 }}:00　　
              {{ i === 0 ? 12 : i < 3 ? 13 : 14 }}:00</b
            >
          </div>
          <p>与门店标准分别取较晚时刻，晚间预订受最终截止限制。为他人代订按门店标准执行。</p>
        </section>
        <button class="outline full" v-if="user" @click="logout">退出登录</button>
      </template>
      <Orders v-else-if="page === 'orders'" :id="id" :just-booked="justBooked" />
      <section v-else-if="page === 'book' && recovery" class="panel" role="status">
        <h2>核实预订结果</h2>
        <p v-if="recovery === 'checking'">正在查询上一次提交的订单…</p>
        <template v-else>
          <p>
            {{
              recovery === 'storage'
                ? '无法读取或保存预订编号，请检查浏览器存储权限。'
                : '暂时无法确认预订结果，请恢复网络后重试。'
            }}
          </p>
          <button class="primary" @click="recover">核实原订单</button>
          <RouterLink class="outline" to="/orders">我的订单</RouterLink>
        </template>
      </section>
      <template v-else>
        <div v-if="home" class="hero">
          <div>
            <span>QIXU　 /　 CITY STAYS</span>
            <h1>城市栖居</h1>
          </div>
        </div>
        <h2 v-if="results">搜索酒店</h2>
        <form class="finder" v-if="home || results" @submit.prevent="search">
          <button type="button" @click="modal = 'city'">
            <MapPin /><span><small>目的地</small>{{ city || '选择城市' }}</span
            ><ChevronDown />
          </button>
          <button type="button" @click="modal = 'dates'" :disabled="!end">
            <CalendarDays /><template v-if="end"
              ><span
                ><small>入住 · {{ week(start) }}</small
                >{{ md(start) }}</span
              ><em>{{ count }} 晚</em
              ><span
                ><small>离店 · {{ week(end) }}</small
                >{{ md(end) }}</span
              ></template
            >
          </button>
          <label
            ><Search /><input
              v-model="q"
              type="search"
              placeholder="酒店名称"
              aria-label="酒店名称"
          /></label>
          <button class="primary" :disabled="!end"><Search />搜索酒店</button>
        </form>
        <BookingMode v-if="user && (home || results)" v-model="other" />
        <div v-if="home || results" class="row heading">
          <h2>{{ home ? '精选酒店' : city + ' · ' + hotels.length + ' 家酒店' }}</h2>
          <button v-if="home" @click="refresh"><RefreshCw />刷新</button
          ><small v-else>{{ count }} 晚 · 每晚价</small>
        </div>
        <button class="notice" v-if="error" @click="refresh">{{ error }} · 重试</button>
        <button v-if="error && page === 'hotel'" class="outline" @click="modal = 'dates'">
          重新选择日期
        </button>
        <div v-if="home || results" class="grid">
          <RouterLink class="hotel" v-for="h in hotels" :key="h.id" :to="'/hotel/' + h.id">
            <div class="photo">
              <img :src="'/images/hotel-' + h.id + '.jpg'" :alt="h.name" /><span>{{ h.city }}</span>
            </div>
            <div class="info">
              <div class="row">
                <h3>{{ h.name }}</h3>
                <span v-if="isFinite(minPrice(h))"
                  ><strong class="price">¥{{ minPrice(h) }}</strong> 起</span
                ><b v-else>无房</b>
              </div>
              <p><MapPin />{{ h.address }}</p>
              <div class="row">
                <small>{{ h.tagline }}</small
                ><ArrowRight />
              </div>
            </div>
          </RouterLink>
        </div>
        <p class="empty" v-if="!hotels.length && !error">
          {{ pending || !end ? '正在查询…' : '未找到匹配的酒店，请调整城市或酒店名称' }}
        </p>
        <template v-if="page === 'hotel' && hotel">
          <section class="detail panel">
            <img :src="'/images/hotel-' + hotel.id + '.jpg'" :alt="hotel.name" />
            <div>
              <h2>{{ hotel.name }}</h2>
              <p><MapPin />{{ hotel.address }}</p>
              <p>{{ hotel.description }}</p>
              <b
                >门店标准　{{ hotel.settings.checkIn }} 入住 · {{ hotel.settings.checkOut }} 退房</b
              >
              <p>凌晨新订当天房也从当日标准入住时刻起受理，不能补订前夜。</p>
              <button class="outline" @click="modal = 'dates'">
                <CalendarDays />{{ dates }}<ChevronDown />
              </button>
            </div>
          </section>
          <BookingMode v-if="user" v-model="other" />
          <Terms :terms="hotel.terms" />
          <h2>选择房型</h2>
          <section class="panel room" v-for="(t, i) in hotel.types" :key="t.id">
            <img :src="'/images/room-' + (i + 1) + '.jpg'" :alt="t.name" />
            <div>
              <h3>{{ t.name }}</h3>
              <p><BedDouble />{{ t.bed }} · {{ t.area }} m²</p>
              <small>全程可订 {{ t.available }} 间</small>
            </div>
            <div class="rate">
              <span
                ><strong class="price">¥{{ t.price }}</strong> / 晚</span
              >
              <button
                class="primary"
                :disabled="!t.available || !!error"
                @click="router.push('/book/' + hotel.id + '/' + t.id)"
              >
                {{ t.available ? '预订' : '售罄' }}
              </button>
            </div>
          </section>
        </template>
        <template v-if="page === 'book' && user">
          <h2>确认预订</h2>
          <section class="panel">
            <h3>{{ hotel?.name }}　{{ room?.name }}</h3>
            <p>{{ dates }} · 1 间 · 到店付</p>
            <p>预订人　{{ user.name }}　{{ user.phone }} · {{ user.level }}会员</p>
            <BookingMode v-model="other" :disabled="!!retry" />
            <template v-if="other"
              ><label
                >主要入住人<input :disabled="!!retry" v-model="name" placeholder="实际入住人姓名"
              /></label>
              <label
                >手机号码<input
                  :disabled="!!retry"
                  v-model="phone"
                  type="tel"
                  placeholder="入住人手机号" /></label
            ></template>
            <p v-else>主要入住人　{{ user.name }}　{{ user.phone }}</p>
            <b v-if="room">全程可订 {{ room.available }} 间</b>
          </section>
          <Terms v-if="hotel" :terms="hotel.terms" />
          <section class="panel">
            <h3>取消须知</h3>
            <p>最终截止前，尚未登记到店的待入住订单可免费取消。入住时请核对主要入住人身份。</p>
          </section>
          <div class="checkout">
            <div class="wrap narrow">
              <p v-if="notice || revised || (room && !room.available)" class="notice">
                {{
                  notice ||
                  (revised ? '价格或条款已更新，请重新确认。' : '当前待遇下已无房，请返回重选。')
                }}
              </p>
              <div class="row">
                <strong class="price">¥{{ (room?.price || 0) * count }}</strong
                ><button @click="modal = 'fee'">明细<ChevronDown /></button>
                <button
                  class="primary"
                  :disabled="busy || (!retry && (!room?.available || !!error))"
                  @click="submit"
                >
                  {{
                    busy
                      ? '提交中…'
                      : retry
                        ? '重试原订单'
                        : revised
                          ? '确认更新并提交'
                          : '提交订单'
                  }}
                </button>
              </div>
            </div>
          </div>
          <Sheet v-if="modal === 'fee'" title="费用明细" @close="modal = ''"
            ><p>{{ room?.name }} · 1 间</p>
            <h3>¥{{ room?.price }} × {{ count }} 晚 = ¥{{ (room?.price || 0) * count }}</h3>
            <p>到店支付，无需在线付款</p></Sheet
          >
        </template>
      </template>
    </main>
    <Sheet v-if="modal === 'city'" title="选择城市" @close="modal = ''"
      ><button
        v-for="c in cities"
        class="outline full"
        :class="{ active: city === c }"
        @click="chooseCity(c)"
      >
        {{ c }}
      </button></Sheet
    >
    <Calendar
      v-if="modal === 'dates'"
      :start="start"
      :end="end"
      :today="today"
      @select="choose"
      @close="modal = ''"
    />
  </div>
</template>
