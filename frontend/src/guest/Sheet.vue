<script setup lang="ts">
import { ref, onMounted, onBeforeUnmount } from 'vue'
import { X } from 'lucide-vue-next'
defineProps<{ title: string }>()
defineEmits(['close'])
const dialog = ref<HTMLDialogElement>()
onMounted(() => dialog.value?.showModal())
onBeforeUnmount(() => dialog.value?.close())
</script>
<template>
  <dialog
    ref="dialog"
    @cancel.prevent="$emit('close')"
    @click.self="$emit('close')"
    :aria-label="title"
  >
    <section>
      <div class="row">
        <h2>{{ title }}</h2>
        <button class="icon" aria-label="关闭" @click="$emit('close')"><X /></button>
      </div>
      <slot />
    </section>
  </dialog>
</template>
