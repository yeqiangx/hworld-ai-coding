<script setup lang="ts">
const other = defineModel<boolean>({ required: true })
defineProps<{ disabled?: boolean }>()
</script>
<template>
  <div class="filters" role="group" aria-label="选择入住人">
    <button
      type="button"
      :disabled="disabled"
      :aria-pressed="!other"
      :class="{ active: !other }"
      @click="other = false"
    >
      本人入住
    </button>
    <button
      type="button"
      :disabled="disabled"
      :aria-pressed="other"
      :class="{ active: other }"
      @click="other = true"
    >
      为他人预订
    </button>
  </div>
</template>
