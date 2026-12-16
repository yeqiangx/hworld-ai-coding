<script setup lang="ts">
import { ref, computed } from 'vue'
import { RefreshCw, ChevronRight } from 'lucide-vue-next'
import { guest, type Order, type State } from '../api'
import { time, nights } from './dates'
import Terms from './Terms.vue'
import Sheet from './Sheet.vue'
import { usePoll } from './poll'
const props = defineProps<{ id?: string; justBooked?: string }>()
const names: Record<State, string> = {
  RESERVED: '待入住',
  CHECKED_IN: '已入住',
  COMPLETED: '已完成',
  CANCELLED: '已取消',
  NO_SHOW: '未到店',
}
const filter = ref<State | ''>('')
const orders = ref<Order[]>([])
const list = computed(() =>
  orders.value.filter((o) => props.id || !filter.value || o.status === filter.value),
)
const selected = ref<Order>(),
  busy = ref(false),
  message = ref('')
const target = computed(() => orders.value.find((o) => o.id === selected.value?.id))
const changed = computed(() => JSON.stringify(target.value) !== JSON.stringify(selected.value))
const { error, pending, refresh } = usePoll(
  () => props.id || '*',
  async (id) =>
    id === '*'
      ? guest.get<Order[]>('/orders')
      : [await guest.get<Order>('/orders/' + encodeURIComponent(id))],
  (result) => (orders.value = result.sort((a, b) => b.createdAt.localeCompare(a.createdAt))),
  () => {
    orders.value = []
    selected.value = undefined
    message.value = ''
  },
)
function confirmCancellation(order: Order) {
  selected.value = order
  message.value = ''
}
async function cancel() {
  if (busy.value || changed.value || !selected.value) return
  busy.value = true
  const id = selected.value.id
  try {
    const order = await guest.post<Order>('/orders/' + encodeURIComponent(id) + '/cancel', {
      reason: '住客主动取消',
    })
    orders.value = orders.value.map((o) => (o.id === id ? order : o))
    selected.value = undefined
    message.value = '订单已取消'
  } catch (e) {
    message.value = (e as Error).message
  } finally {
    busy.value = false
    refresh()
  }
}
</script>
<template>
  <div class="row">
    <h2>{{ id ? '订单详情' : '我的订单' }}</h2>
    <button class="icon" @click="refresh"><RefreshCw />刷新</button>
  </div>
  <div class="filters" v-if="!id">
    <button :class="{ active: !filter }" @click="filter = ''">全部</button
    ><button
      v-for="(name, state) in names"
      :class="{ active: filter === state }"
      @click="filter = state"
    >
      {{ name }}
    </button>
  </div>
  <p class="notice" v-if="error || message">{{ error || message }}</p>
  <p class="empty" v-if="!list.length && !error">{{ pending ? '正在查询…' : '暂无相关订单' }}</p>
  <template v-for="o in list" :key="o.id">
    <p
      v-if="justBooked === o.id && o.status === 'RESERVED' && !o.waiting && !o.overdue"
      class="notice"
      role="status"
    >
      预订成功 · 到店支付
    </p>
    <section class="panel">
      <div class="row">
        <h3>{{ o.hotelName }}</h3>
        <strong class="gold">{{ names[o.status] }}</strong>
      </div>
      <p v-if="o.waiting" class="notice">已到店待安排 · 前台正在协调，请与前台保持联系</p>
      <p v-else-if="o.overdue && o.status === 'RESERVED'" class="notice">
        已超保留时间，请尽快联系前台
      </p>
      <p v-if="o.status === 'NO_SHOW'">最终截止前未到店，订单已失效，请重新预订。</p>
      <p>{{ o.start }} 至 {{ o.end }} · {{ nights(o.start, o.end) }} 晚</p>
      <div class="row">
        <span>{{ o.typeName }} · 1 间</span><strong>¥{{ o.total }} · 到店付</strong>
      </div>
      <p>入住人　{{ o.guestName }} {{ id ? o.guestPhone : '' }}</p>
      <template v-if="id">
        <p>预订人　{{ o.bookerName }} {{ o.bookerPhone }}</p>
        <hr />
        <div class="line">
          订单号 <b>{{ o.id }}</b>
        </div>
        <div class="line">
          预订时间 <b>{{ time(o.createdAt) }}</b>
        </div>
        <div class="line" v-if="o.arrivedAt">
          登记到店 <b>{{ time(o.arrivedAt) }}</b>
        </div>
        <div class="line" v-if="o.checkedInAt">
          实际入住 <b>{{ time(o.checkedInAt) }}</b>
        </div>
        <div class="line" v-if="o.checkedOutAt">
          实际退房 <b>{{ time(o.checkedOutAt) }}</b>
        </div>
        <div class="line" v-if="o.cancelledAt">
          取消时间 <b>{{ time(o.cancelledAt) }}</b>
        </div>
        <p v-if="o.cancelReason">取消原因　{{ o.cancelReason }}</p>
      </template>
      <div class="actions">
        <button
          class="outline"
          v-if="o.status === 'RESERVED' && !o.waiting"
          @click="confirmCancellation(o)"
        >
          取消订单
        </button>
        <RouterLink class="primary" v-if="!id" :to="'/orders/' + o.id"
          >订单详情<ChevronRight
        /></RouterLink>
      </div>
    </section>
    <Terms v-if="id" :terms="o" />
  </template>
  <Sheet v-if="selected" title="确认取消订单？" @close="!busy && (selected = undefined)">
    <p>{{ selected.hotelName }} · {{ selected.typeName }}</p>
    <p>{{ selected.start }} 至 {{ selected.end }} · {{ selected.guestName }}</p>
    <p>免费取消，取消后无法恢复。</p>
    <p class="notice" v-if="changed">
      订单已更新，请关闭后重新核对。{{ target ? names[target.status] : '' }}
    </p>
    <p class="notice" v-if="message">{{ message }}</p>
    <div class="actions">
      <button class="outline" :disabled="busy" @click="selected = undefined">返回</button
      ><button class="primary" :disabled="busy || changed" @click="cancel">确认取消</button>
    </div>
  </Sheet>
</template>
