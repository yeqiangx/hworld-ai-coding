<script setup lang="ts">
import type { Terms } from '../api'
import { time } from './dates'
defineProps<{ terms: Terms }>()
</script>
<template>
  <section class="panel">
    <h3>入住条款 · {{ terms.level }}</h3>
    <p>{{ terms.reason }}</p>
    <div class="line">
      标准入住 <b>{{ time(terms.checkInAt) }} 起</b>
    </div>
    <div class="line">
      约定退房 <b>{{ time(terms.checkOutAt) }} 前</b>
    </div>
    <div class="line">
      保留至 <b class="gold">{{ time(terms.holdUntil) }}</b>
    </div>
    <div class="line">
      最终入住截止 <b>{{ time(terms.deadline) }}</b>
    </div>
    <p>
      到店后视房态安排，不保证固定交房时间。未登记到店时，超保留后酒店可取消订单，至最终截止仍未到店则整单失效。
    </p>
  </section>
</template>
