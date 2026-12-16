import { ref, watch, onUnmounted, type WatchSource } from 'vue'

// Only the latest query may publish results, including after a route or account change.
export function usePoll<T>(
  source: WatchSource<string>,
  load: (key: string) => Promise<T>,
  apply: (data: T) => void,
  reset: () => void,
) {
  const error = ref(''),
    pending = ref(false)
  let seq = 0,
    key = ''
  async function refresh() {
    if (!key) return
    const id = ++seq
    pending.value = true
    try {
      const result = await load(key)
      if (id === seq) {
        apply(result)
        error.value = ''
      }
    } catch (e) {
      if (id === seq) error.value = (e as Error).message
    } finally {
      if (id === seq) pending.value = false
    }
  }
  watch(
    source,
    (value) => {
      seq++
      key = value
      pending.value = false
      error.value = ''
      reset()
      refresh()
    },
    { immediate: true, flush: 'sync' },
  )
  function resume() {
    if (!document.hidden) refresh()
  }
  const timer = setInterval(() => {
    if (!pending.value) resume()
  }, 2000)
  document.addEventListener('visibilitychange', resume)
  onUnmounted(() => {
    key = ''
    seq++
    clearInterval(timer)
    document.removeEventListener('visibilitychange', resume)
  })
  return { refresh, error, pending }
}
