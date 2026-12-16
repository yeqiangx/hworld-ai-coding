<script setup lang="ts">
import { ref, computed } from 'vue'
import { ChevronLeft, ChevronRight } from 'lucide-vue-next'
import { add, iso, md, nights } from './dates'
import Sheet from './Sheet.vue'
const props = defineProps<{ start: string; end: string; today: string }>()
defineEmits(['close', 'select'])
const first = ref(props.start < props.today ? props.today : props.start)
const last = ref(props.end > first.value ? props.end : '')
const month = ref(first.value.slice(0, 7) + '-01')
const next = computed(() => iso(new Date(add(month.value, 32))).slice(0, 7) + '-01')
const offset = computed(() => (new Date(month.value).getUTCDay() + 6) % 7)
function select(day: string) {
  if (last.value || day <= first.value) {
    first.value = day
    last.value = ''
  } else last.value = day
}
</script>
<template>
  <Sheet :title="last ? '选择住宿日期' : '请选择离店日'" @close="$emit('close')">
    <div class="row month">
      <button
        class="icon"
        aria-label="上个月"
        :disabled="month.slice(0, 7) <= today.slice(0, 7)"
        @click="month = add(month, -1).slice(0, 7) + '-01'"
      >
        <ChevronLeft />
      </button>
      <b>{{ month.slice(0, 4) }} 年 {{ Number(month.slice(5, 7)) }} 月</b>
      <button class="icon" aria-label="下个月" @click="month = next"><ChevronRight /></button>
    </div>
    <div class="days">
      <small v-for="d in '一二三四五六日'">{{ d }}</small>
      <span v-for="i in offset" />
      <button
        v-for="day in Array.from({ length: nights(month, next) }, (_, i) => add(month, i))"
        :key="day"
        :aria-label="day"
        :disabled="day < today"
        :class="{ active: day === first || day === last, range: day > first && day < last }"
        @click="select(day)"
      >
        {{ Number(day.slice(-2))
        }}<small>{{
          day === first ? '入住' : day === last ? '离店' : day === today ? '今天' : ''
        }}</small>
      </button>
    </div>
    <button class="primary full" :disabled="!last" @click="$emit('select', first, last)">
      {{ md(first) }} — {{ last ? md(last) + ' · ' + nights(first, last) + ' 晚' : '选择离店日' }}
    </button>
  </Sheet>
</template>
