<script setup lang="ts">
import { computed, ref, nextTick, onMounted, watch, onUnmounted } from 'vue'
import { X, ArrowLeft } from 'lucide-vue-next'
import { staff, type Board, type Order, type DeskCancellation } from '../api'
import { states, physical, stamp, active, risk, flag, staying, pending } from './model'
const props = defineProps<{ target: { no?: string; id?: string }; board: Board; error: string }>()
const emit = defineEmits<{ close: []; refresh: []; done: [msg: string] }>()
const dialog = ref<HTMLDialogElement>(),
  id = ref(props.target.id)
onMounted(() => dialog.value?.showModal())
const room = computed(() => props.board.rooms.find((r) => r.roomNo === props.target.no))
const o = computed(() => props.board.orders.find((x) => x.id === id.value))
const assigned = computed(() => props.board.rooms.find((r) => r.roomNo === o.value?.roomNo))
const labels = {
  'check-in': '办理入住',
  'check-out': '办理退房',
  extend: '延长保留',
  cancel: '取消订单',
  clean: '确认清洁完成',
  wait: '登记已到店待安排',
}
type Action = keyof typeof labels
const mode = ref<Action>(),
  busy = ref(false),
  message = ref(''),
  snapshot = ref('')
const signature = computed(() => JSON.stringify(o.value || room.value))
const stale = computed(() => mode.value && signature.value !== snapshot.value)
const guestName = ref(''),
  verified = ref(false),
  cancellationIntent = ref<DeskCancellation['intent']>('NO_ARRIVAL'),
  abandonmentConfirmed = ref(false),
  reason = ref(''),
  until = ref(''),
  selected = ref('')
const available = ref<string[]>(),
  roomError = ref('')
const canStart = computed(
  () =>
    o.value &&
    pending(o.value) &&
    props.board.now >= o.value.checkInAt &&
    props.board.now < (o.value.waiting ? o.value.checkOutAt : o.value.deadline),
)
const canExtend = computed(
  () => o.value && pending(o.value) && !o.value.waiting && o.value.holdUntil < o.value.deadline,
)
const checking = computed(() => mode.value === 'check-in')
const action = computed(() =>
  checking.value && available.value?.length === 0 ? 'wait' : mode.value,
)
let seq = 0
async function load() {
  const key = ++seq
  if (!checking.value || stale.value || !canStart.value) return
  try {
    const rooms = await staff.get<string[]>('/orders/' + id.value + '/rooms')
    if (key !== seq) return
    available.value = rooms
    roomError.value = ''
    if (!selected.value && rooms.includes(o.value!.roomNo!)) selected.value = o.value!.roomNo!
  } catch (e) {
    if (key === seq) roomError.value = (e as Error).message
  }
}
watch(() => props.board, load)
onUnmounted(() => seq++)
function start(a?: Action) {
  mode.value = a
  snapshot.value = signature.value
  reason.value = message.value = roomError.value = guestName.value = selected.value = ''
  verified.value = false
  abandonmentConfirmed.value = false
  // Preserve the intent chosen when the dialog opened, even if polling updates the order.
  cancellationIntent.value = o.value?.waiting ? 'GUEST_GAVE_UP' : 'NO_ARRIVAL'
  available.value = undefined
  until.value = o.value?.deadline.slice(0, 16) || ''
  void load()
}
watch(id, () => dialog.value?.scrollTo(0, 0))
watch(mode, async (a) => {
  await nextTick()
  if (a) dialog.value?.querySelector('form')?.scrollIntoView({ block: 'nearest' })
  else dialog.value?.scrollTo(0, 0)
})
function back() {
  if (busy.value) return
  if (mode.value) start()
  else if (id.value && props.target.no) id.value = undefined
  else emit('close')
}
async function submit() {
  const a = action.value,
    x = o.value
  if (!a || busy.value || stale.value) return
  if (
    a === 'cancel' &&
    cancellationIntent.value === 'GUEST_GAVE_UP' &&
    !abandonmentConfirmed.value
  ) {
    message.value = '请先确认客人已明确放弃入住'
    return
  }
  if (checking.value) {
    if (!verified.value || guestName.value.trim() !== x?.guestName) {
      message.value = '请核对实际到店姓名，须与主要入住人一致并完成核验'
      return
    }
    if (
      !canStart.value ||
      roomError.value ||
      !available.value ||
      (a === 'check-in' && !available.value.includes(selected.value))
    ) {
      message.value = '请重新核实入住时间与可交付房间'
      return
    }
  }
  if ((a === 'cancel' || a === 'wait') && !reason.value.trim()) {
    message.value = '请填写原因'
    return
  }
  const holdUntil = until.value.length === 16 ? until.value + ':00' : until.value
  if (
    a === 'extend' &&
    x &&
    (holdUntil <= props.board.now || holdUntil <= x.holdUntil || holdUntil > x.deadline)
  ) {
    message.value = '新期限须晚于当前时间和原期限，且不超过最终截止'
    return
  }
  busy.value = true
  message.value = ''
  try {
    if (a === 'clean') {
      await staff.post('/rooms/' + room.value!.roomNo + '/clean', { version: room.value!.version })
      emit('done', room.value!.roomNo + ' 已确认空净')
    } else {
      const verify = { guestName: guestName.value.trim(), verified: verified.value }
      const body = {
        'check-in': { ...verify, roomNo: selected.value },
        wait: { ...verify, reason: reason.value.trim() },
        cancel: {
          intent: cancellationIntent.value,
          reason: reason.value.trim(),
        } satisfies DeskCancellation,
        extend: { holdUntil },
        'check-out': {},
      }
      const result = await staff.post<Order>('/orders/' + id.value + '/' + a, body[a])
      emit(
        'done',
        labels[a] +
          '成功' +
          (a === 'check-in'
            ? ' · ' + result.roomNo + ' 房 · ' + stamp(result.checkedInAt)
            : a === 'check-out'
              ? ' · ' + stamp(result.checkedOutAt) + ' · 待清洁'
              : ''),
      )
    }
    emit('close')
  } catch (e) {
    message.value = (e as Error).message
    emit('refresh')
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <dialog ref="dialog" @cancel.prevent="back" @click.self="!busy && emit('close')">
    <article>
      <div class="line bar">
        <button v-if="mode || (id && target.no)" @click="back"><ArrowLeft />返回</button>
        <h2>{{ mode ? labels[mode] : id ? '订单详情' : '房间详情' }}</h2>
        <button aria-label="关闭" class="push" :disabled="busy" @click="emit('close')">
          <X />
        </button>
      </div>
      <p class="warn" v-if="error">{{ error }}</p>
      <template v-if="room && !id">
        <h2>
          {{ room.floor }}F · {{ room.roomNo }}　{{ room.typeName }}　<b :class="room.status">{{
            physical[room.status]
          }}</b>
        </h2>
        <p class="warn">{{ risk(room, board) }}</p>
        <button v-if="room.status === 'DIRTY' && !mode" class="primary" @click="start('clean')">
          清洁完成
        </button>
        <p v-if="mode === 'clean'">
          已现场核实 {{ room.roomNo }} 清洁完成？确认后房间将转为空净，预排订单仍须单独核验入住。
        </p>
        <template v-else>
          <h3>在住与有效预排</h3>
          <p v-if="!active(room, board).length">暂无在住或预排订单</p>
          <button class="entry" v-for="x in active(room, board)" @click="id = x.id">
            <b :class="x.status">{{ states[x.status] }}</b> {{ x.guestName }}　{{ x.level }}　<em
              class="warn"
              >{{ flag(x, board) }}</em
            >
            <br />{{ stamp(x.checkInAt).slice(0, 16) }} → {{ stamp(x.checkOutAt).slice(0, 16) }}
            <br />{{ x.id }}　·　{{ staying(x) ? '查看退房' : '查看接待与保留' }} ›
          </button>
        </template>
      </template>
      <template v-else-if="o">
        <h3>
          <b :class="o.status">{{ states[o.status] }}</b> {{ o.id }}　<em class="warn">{{
            flag(o, board)
          }}</em>
        </h3>
        <dl>
          <dt>主要入住人</dt>
          <dd>{{ o.guestName }}　{{ o.guestPhone }}</dd>
          <dt>预订人</dt>
          <dd>{{ o.bookerName }}　{{ o.bookerPhone }} {{ o.other ? '代订' : '' }}</dd>
          <dt>{{ pending(o) ? '预排房' : '房间' }}</dt>
          <dd>{{ o.typeName }}　{{ o.roomNo || '—' }}</dd>
          <dt>原订单金额</dt>
          <dd>¥{{ o.total }}　·　¥{{ o.price }} / 晚 · 到店付</dd>
          <dt>标准入住</dt>
          <dd>{{ stamp(o.checkInAt) }}</dd>
          <dt>约定退房</dt>
          <dd>{{ stamp(o.checkOutAt) }}</dd>
          <dt>保留至</dt>
          <dd>{{ stamp(o.holdUntil) }}</dd>
          <dt>最终入住截止</dt>
          <dd>{{ stamp(o.deadline) }}</dd>
          <dt>适用权益</dt>
          <dd>{{ o.level }} · {{ o.reason }}</dd>
          <template v-if="o.arrivedAt"
            ><dt>登记到店</dt>
            <dd>{{ stamp(o.arrivedAt) }} {{ o.arrivalReason }}</dd></template
          >
          <template v-if="o.checkedInAt"
            ><dt>实际入住</dt>
            <dd>{{ stamp(o.checkedInAt) }}</dd></template
          >
          <template v-if="o.checkedOutAt"
            ><dt>实际退房</dt>
            <dd>{{ stamp(o.checkedOutAt) }}</dd></template
          >
          <template v-if="o.cancelledAt"
            ><dt>取消时间</dt>
            <dd>{{ stamp(o.cancelledAt) }} {{ o.cancelReason }}</dd></template
          >
        </dl>
        <p v-if="pending(o) && !canStart" class="warn">
          {{ board.now < o.checkInAt ? '尚未到标准入住时间' : '已过办理期限，请人工处理' }}
        </p>
        <p v-if="staying(o) && o.end > board.days[0]">计划离店日当日或之后可办理退房</p>
        <div class="line" v-if="!mode">
          <button class="primary" v-if="canStart" @click="start('check-in')">办理入住</button>
          <button v-if="canExtend" @click="start('extend')">延长保留</button>
          <button
            class="warn"
            v-if="pending(o) && (o.waiting || o.overdue)"
            @click="start('cancel')"
          >
            取消订单
          </button>
          <button
            class="primary"
            v-if="staying(o) && o.end <= board.days[0]"
            @click="start('check-out')"
          >
            办理退房
          </button>
        </div>
      </template>
      <p v-else>记录已变更，请刷新</p>
      <form v-if="mode && action" @submit.prevent="submit">
        <fieldset :disabled="busy || !!stale">
          <template v-if="checking">
            <p v-if="assigned">
              预排房 {{ assigned.roomNo }} · {{ physical[assigned.status] }}　{{
                risk(assigned, board)
              }}
            </p>
            <p v-if="roomError" class="warn">{{ roomError }}</p>
            <p v-else-if="!available">正在复核可交付房间…</p>
            <template v-else-if="available.length">
              <label
                >同房型可交付房间<select required v-model="selected">
                  <option value="" disabled>请选择房号</option>
                  <option v-for="n in available" :value="n">
                    {{ n }} {{ n === o?.roomNo ? '（预排）' : '' }}
                  </option>
                </select></label
              >
              <p class="warn" v-if="selected && !available.includes(selected)">
                所选房间已不可用，请重新选择
              </p>
            </template>
            <p v-else class="warn">
              全程可交付的同型空净房不足。{{
                o?.waiting ? '已登记，请待房间可用后复核。' : '请核验后登记到店，保留原预排。'
              }}
            </p>
            <label
              >实际到店姓名<input required v-model.trim="guestName" placeholder="输入虚构姓名核对"
            /></label>
            <label
              ><input required type="checkbox" v-model="verified" />
              已核验实际入住人身份（模拟）</label
            >
          </template>
          <label v-if="mode === 'extend'"
            >新保留截止<input
              type="datetime-local"
              v-model="until"
              required
              :max="o?.deadline.slice(0, 16)"
          /></label>
          <p v-if="mode === 'check-out'">
            确认已核对住客、房号、离店日期及原金额？退房后将转待清洁。
          </p>
          <p class="warn" v-if="mode === 'cancel'">
            {{
              cancellationIntent === 'GUEST_GAVE_UP' ? '客人放弃入住' : '超保留取消'
            }}，将释放预排，无法恢复。
          </p>
          <label v-if="mode === 'cancel' && cancellationIntent === 'GUEST_GAVE_UP'">
            <input required type="checkbox" v-model="abandonmentConfirmed" /> 客人已明确表示放弃入住
          </label>
          <label v-if="action === 'cancel' || (action === 'wait' && !o?.waiting)"
            >{{
              action === 'wait'
                ? '无法交付'
                : cancellationIntent === 'GUEST_GAVE_UP'
                  ? '客人放弃'
                  : '超保留取消'
            }}原因（仅门店可见）<input required maxlength="500" v-model="reason"
          /></label>
          <p role="alert" class="warn">{{ message }}</p>
          <button
            class="primary"
            :disabled="
              checking &&
              (!canStart ||
                !!roomError ||
                !available ||
                (action === 'wait' ? o?.waiting : !available.includes(selected)))
            "
          >
            {{ busy ? '处理中…' : (action === 'clean' ? '' : '确认') + labels[action] }}
          </button>
        </fieldset>
        <p v-if="stale" class="warn">记录已变更，请返回详情重新核实。</p>
      </form>
    </article>
  </dialog>
</template>
