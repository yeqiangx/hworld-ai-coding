<script setup lang="ts">
import { computed, ref, watch, onUnmounted } from 'vue'
import { ApiError, staff, type Board, type Order, type Room, type Settings } from '../api'
import { states, physical, active, flag, short, risk, pending, staying, stamp } from './model'
import Brand from '../Brand.vue'
import Detail from './Detail.vue'
import {
  PanelsTopLeft,
  ClipboardList,
  SlidersHorizontal,
  RefreshCw,
  LogOut,
  BedDouble,
  Sparkles,
  Brush,
  CalendarDays,
  LayoutGrid,
  Building2,
} from 'lucide-vue-next'
import './desk.css'
const { user } = staff
const username = ref('desk1'),
  password = ref('Stay2026!'),
  busy = ref(false),
  error = ref(''),
  success = ref('')
function fill(i: number) {
  username.value = 'desk' + i
  password.value = 'Stay2026!'
}
async function auth() {
  busy.value = true
  error.value = ''
  try {
    if (user.value) await staff.logout()
    else await staff.login(username.value, password.value)
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
  }
}
const pages = ['房态管理', '订单管理', '业务设置']
const page = ref(0),
  calendar = ref(false),
  b = ref<Board>(),
  target = ref<{ id?: string; no?: string }>()
const q = ref(''),
  date = ref(''),
  state = ref(''),
  settings = ref<Settings>(),
  base = ref('')
function reset() {
  q.value = date.value = state.value = ''
}
let generation = 0,
  polling = false
async function refresh(force = true) {
  if (!user.value || (!force && (polling || document.hidden))) return
  const key = ++generation
  polling = true
  try {
    const next = await staff.get<Board>('/board')
    if (key !== generation) return
    b.value = next
    error.value = ''
    if (!settings.value || base.value === JSON.stringify(settings.value)) restore()
  } catch (e) {
    if (key === generation) error.value = '同步失败，请刷新核实。' + (e as Error).message
  } finally {
    if (key === generation) polling = false
  }
}
function restore() {
  if (b.value) {
    settings.value = { ...b.value.settings }
    base.value = JSON.stringify(settings.value)
    configError.value = ''
  }
}
const conflict = computed(() => settings.value?.version !== b.value?.settings.version)
const configError = ref('')
async function save() {
  if (busy.value || conflict.value) return
  const s = settings.value!
  if (s.hold <= s.checkIn) {
    configError.value = '默认保留时刻须晚于标准入住'
    return
  }
  busy.value = true
  configError.value = ''
  try {
    const saved = await staff.put<Settings>('/settings', s)
    if (b.value) {
      b.value.settings = saved
      restore()
      done('门店设置已保存，仅适用于新订单')
    }
  } catch (e) {
    configError.value = (e as Error).message
    if (e instanceof ApiError && e.status === 409) await refresh()
  } finally {
    busy.value = false
  }
}
let notice: number
function done(msg: string) {
  success.value = msg
  clearTimeout(notice)
  notice = window.setTimeout(() => (success.value = ''), 4500)
  void refresh()
}
watch(
  () => user.value?.username,
  () => {
    generation++
    polling = false
    target.value = b.value = settings.value = undefined
    reset()
    page.value = 0
    calendar.value = false
    error.value = configError.value = success.value = ''
    void refresh()
  },
  { immediate: true },
)
const resume = () => {
  if (!document.hidden) void refresh()
}
document.addEventListener('visibilitychange', resume)
window.addEventListener('pageshow', resume)
const timer = window.setInterval(() => refresh(false), 2000)
onUnmounted(() => {
  generation++
  clearTimeout(notice)
  clearInterval(timer)
  document.removeEventListener('visibilitychange', resume)
  window.removeEventListener('pageshow', resume)
})
const today = computed(() => b.value?.days[0] || '')
const results = computed(
  () =>
    b.value?.orders.filter(
      (o) =>
        (!date.value || o.start === date.value) &&
        (!state.value ||
          (state.value === 'wait' ? o.waiting && pending(o) : state.value === o.status)) &&
        [o.id, o.guestName, o.guestPhone, o.bookerName, o.bookerPhone].some((x) =>
          x.toLowerCase().includes(q.value.trim().toLowerCase()),
        ),
    ) || [],
)
const stats = computed(() => {
  const { orders, rooms, daily } = b.value!,
    day = today.value,
    arrivals = orders.filter(pending)
  return {
    总房间: rooms.length,
    空净: rooms.filter((r) => r.status === 'CLEAN').length,
    在住: rooms.filter((r) => r.status === 'OCCUPIED').length,
    待清洁: rooms.filter((r) => r.status === 'DIRTY').length,
    今日预抵: arrivals.filter((o) => o.start === day).length,
    跨午夜: arrivals.filter((o) => o.start < day).length,
    到店待安排: arrivals.filter((o) => o.waiting).length,
    今日待退: orders.filter((o) => staying(o) && o.end === day).length,
    超保留: arrivals.filter((o) => o.overdue && !o.waiting).length,
    今晚可售: daily.filter((d) => d.date === day).reduce((n, d) => n + d.available, 0),
  }
})
const floors = computed(() =>
  Array.from(new Set(b.value?.rooms.map((r) => r.floor))).sort((a, c) => a - c),
)
const types = computed(() => new Map(b.value?.rooms.map((r) => [r.typeId, r.typeName])))
const rows = computed(
  () =>
    b.value?.rooms.map((r) => {
      const orders = active(r, b.value!)
      return {
        r,
        stay: orders.find(staying),
        next: orders.find(pending),
        more: orders.filter(pending).length - 1,
        nights: b.value!.days.map((day) => orders.find((o) => o.start <= day && day < o.end)),
      }
    }) || [],
)
function showOrder(o: Order) {
  target.value = { id: o.id }
}
function showRoom(r: Room) {
  target.value = { no: r.roomNo }
}
function counts(id: string, day: string) {
  const d = b.value!.daily.find((x) => x.typeId === id && x.date === day)
  return d ? d.unassigned + ' / ' + d.available : '—'
}
</script>
<template>
  <div class="desk">
    <div class="signin" v-if="!user">
      <div class="photo"><Brand /></div>
      <form @submit.prevent="auth">
        <a href="#/">← 返回住客端</a>
        <small>QIXU · FRONT DESK</small>
        <h1>前台登录</h1>
        <p>选择门店，填入示例账号</p>
        <div class="line">
          <button
            v-for="(name, i) in ['外滩里', '静安庭', '西湖畔']"
            type="button"
            :class="{ active: username === 'desk' + (i + 1) }"
            @click="fill(i + 1)"
          >
            {{ name }}
          </button>
        </div>
        <label>员工账号<input v-model.trim="username" required autocomplete="username" /></label>
        <label
          >密码<input v-model="password" type="password" required autocomplete="current-password"
        /></label>
        <p class="warn" v-if="error">{{ error }}</p>
        <button class="primary" :disabled="busy">{{ busy ? '登录中…' : '进入工作台' }}</button>
      </form>
    </div>
    <template v-else>
      <header>
        <Brand />
        <nav>
          <button v-for="(name, i) in pages" :class="{ chosen: i === page }" @click="page = i">
            <component :is="[PanelsTopLeft, ClipboardList, SlidersHorizontal][i]" />{{ name }}
          </button>
        </nav>
        <span><Building2 /> {{ user.hotelName || b?.hotelName }}　·　{{ user.name }}</span
        ><button @click="auth" :disabled="busy"><LogOut />退出</button>
      </header>
      <main>
        <div class="line">
          <h1>{{ pages[page] }}</h1>
          <span class="push">更新于 {{ stamp(b?.now) }}</span
          ><button @click="refresh()"><RefreshCw />刷新</button>
        </div>
        <p role="alert" class="warn" v-if="error">{{ error }}</p>
        <template v-if="b">
          <template v-if="page === 0">
            <div class="stats">
              <div v-for="(value, name) in stats">
                {{ name }}<strong>{{ value }}</strong>
              </div>
            </div>
            <div class="line">
              <div class="switch">
                <button :class="{ active: !calendar }" @click="calendar = false">
                  <LayoutGrid />当前房态</button
                ><button :class="{ active: calendar }" @click="calendar = true">
                  <CalendarDays />七天日历
                </button>
              </div>
              <span class="push">今晚可售按门店标准住一晚计算</span>
            </div>
            <template v-if="!calendar">
              <section v-for="floor in floors">
                <h3>
                  {{ floor }}F <span>／ {{ floor }} 层</span>
                </h3>
                <div class="rooms">
                  <button
                    v-for="{ r, stay, next, more } in rows.filter((x) => x.r.floor === floor)"
                    :class="r.status"
                    @click="showRoom(r)"
                  >
                    <div class="line">
                      <strong>{{ r.roomNo }}</strong
                      ><b class="push"
                        ><component
                          :is="{ CLEAN: Sparkles, OCCUPIED: BedDouble, DIRTY: Brush }[r.status]"
                        />{{ physical[r.status] }}</b
                      >
                    </div>
                    <span>{{ r.typeName }}</span>
                    <div v-if="stay" :class="{ warn: stay.checkOutAt < b.now }">
                      {{ flag(stay, b) || '约退' }} {{ short(stay.checkOutAt) }}
                    </div>
                    <div v-if="next" :class="{ warn: next.waiting || next.overdue }">
                      {{ flag(next, b) || '待入住' }} {{ next.start.slice(5) }}
                      {{ more > 0 ? '+' + more : '' }}
                    </div>
                  </button>
                </div>
              </section>
            </template>
            <template v-else>
              <div class="line legend">
                <b>未排</b><b class="RESERVED">预排</b><b class="CHECKED_IN">在住</b>每夜显示未排 /
                可售，按门店标准逐夜计算，连住须另查
              </div>
              <div class="scroll">
                <table class="grid">
                  <thead>
                    <tr>
                      <th>房型 · 未排 / 可售</th>
                      <th v-for="d in b.days">{{ d === today ? '今 ' : '' }}{{ d.slice(5) }}</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr v-for="[id, name] in types">
                      <td>{{ name }}</td>
                      <td v-for="d in b.days">{{ counts(id, d) }}</td>
                    </tr>
                    <tr v-for="{ r, nights } in rows">
                      <td>
                        <button @click="showRoom(r)">
                          {{ r.roomNo }} {{ r.typeName }} · {{ physical[r.status] }}
                        </button>
                        <div class="warn">{{ risk(r, b) }}</div>
                      </td>
                      <td v-for="o in nights">
                        <button v-if="o" :class="o.status" @click="showOrder(o)">
                          {{ o.guestName }}</button
                        ><span v-else>未排</span>
                      </td>
                    </tr>
                  </tbody>
                </table>
              </div>
            </template>
          </template>
          <template v-else-if="page === 1">
            <div class="line filters">
              <input v-model="q" type="search" placeholder="订单号、双方姓名或手机号" /><label
                >入住日 <input type="date" v-model="date"
              /></label>
              <select v-model="state">
                <option value="">全部状态</option>
                <option v-for="(s, k) in states" :value="k">{{ s }}</option>
                <option value="wait">已到店待安排</option></select
              ><button @click="reset">重置</button
              ><span class="push">共 {{ results.length }} 单</span>
            </div>
            <div class="scroll">
              <table>
                <thead>
                  <tr>
                    <th>订单号</th>
                    <th>入住人 / 等级</th>
                    <th>房型 / 房号</th>
                    <th>标准入住 → 约定退房</th>
                    <th>状态 / 提示</th>
                    <th>操作</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="o in results" :key="o.id" @click="showOrder(o)" class="click">
                    <td>{{ o.id }}</td>
                    <td>
                      {{ o.guestName }}<br /><span>{{ o.level }}</span>
                    </td>
                    <td>
                      {{ o.typeName }}<br />{{ pending(o) ? '预排 ' : '' }}{{ o.roomNo || '—' }}
                    </td>
                    <td>
                      {{ stamp(o.checkInAt).slice(0, 16) }}<br />{{
                        stamp(o.checkOutAt).slice(0, 16)
                      }}
                    </td>
                    <td>
                      <b :class="o.status">{{ states[o.status] }}</b>
                      <div class="warn">{{ flag(o, b) }}</div>
                    </td>
                    <td>
                      <button>
                        详情{{ pending(o) ? ' · 接待' : staying(o) ? ' · 退房' : '' }}
                      </button>
                    </td>
                  </tr>
                </tbody>
              </table>
              <p v-if="!results.length">没有符合条件的订单，请调整筛选条件</p>
            </div>
          </template>
          <form v-else-if="settings" class="panel" @submit.prevent="save">
            <h2>{{ b.hotelName }}</h2>
            <p>保存后只适用于新订单，已确认的订单沿用原条款。</p>
            <fieldset :disabled="busy">
              <label>标准入住<input type="time" required v-model="settings.checkIn" /></label>
              <label>标准退房<input type="time" required v-model="settings.checkOut" /></label>
              <label>默认保留至<input type="time" required v-model="settings.hold" /></label>
              <label
                >晚间新单保留时长（小时）<input
                  type="number"
                  min="1"
                  required
                  v-model.number="settings.lateHours"
              /></label>
              <label
                >最终入住截止（次日）<input required type="time" v-model="settings.cutoff"
              /></label>
              <p>实际保留不晚于最终截止，最终截止不晚于本单约定退房。</p>
              <p class="warn" v-if="conflict">设置已被其他人修改，请重新载入后核实</p>
              <p class="warn" v-else>{{ configError }}</p>
              <div class="line">
                <button type="button" @click="restore">重新载入</button
                ><button class="primary" :disabled="conflict">保存设置</button>
              </div>
            </fieldset>
          </form>
          <Detail
            v-if="target"
            :target="target"
            :board="b"
            :error="error"
            @close="target = undefined"
            @done="done"
            @refresh="refresh()"
          />
        </template>
        <div class="toast" role="status" v-if="success">{{ success }}</div>
      </main>
    </template>
  </div>
</template>
