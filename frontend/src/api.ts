import { ref } from 'vue'
import type { Role, User } from '../../contracts/api'
export * from '../../contracts/api'

export class ApiError extends Error {
  constructor(
    message: string,
    readonly status: number,
  ) {
    super(message)
  }
}

function session(role: Role) {
  const key = 'qixu.' + role
  const user = ref<User | null>(null)
  let token = localStorage.getItem(key)
  function clear() {
    if (localStorage.getItem(key) === token) localStorage.removeItem(key)
    token = null
    user.value = null
  }
  window.addEventListener('storage', (event) => {
    if ((event.key === key || event.key === null) && localStorage.getItem(key) !== token) {
      token = localStorage.getItem(key)
      user.value = null
      if (location.hash.startsWith('#/admin') === (role === 'STAFF')) location.reload()
    }
  })
  async function request<T>(method: string, path: string, body?: unknown): Promise<T> {
    const current = token
    const headers = new Headers()
    if (current && path !== '/login') headers.set('Authorization', 'Bearer ' + current)
    if (body !== undefined) headers.set('Content-Type', 'application/json')
    try {
      const response = await fetch('/api' + path, {
        method,
        headers,
        body: JSON.stringify(body),
        cache: 'no-store',
        signal: AbortSignal.timeout(12000),
      })
      const data = await response.json().catch(() => null)
      if (current !== token) throw new Error()
      if (response.status === 401 && path !== '/login') clear()
      if (!response.ok)
        throw new ApiError(data?.message || '服务暂时不可用，请重试', response.status)
      if (data === null) throw new Error()
      return data
    } catch (e) {
      if (e instanceof ApiError) throw e
      throw new ApiError('连接中断，请检查网络并重试', 0)
    }
  }
  return {
    user,
    get: <T>(path: string) => request<T>('GET', path),
    post: <T>(path: string, body: unknown) => request<T>('POST', path, body),
    put: <T>(path: string, body: unknown) => request<T>('PUT', path, body),
    async restore() {
      if (token && !user.value) user.value = await request<User>('GET', '/me')
    },
    async login(username: string, password: string) {
      const data = await request<{ token: string; user: User }>('POST', '/login', {
        role,
        username,
        password,
      })
      token = data.token
      localStorage.setItem(key, token)
      user.value = data.user
    },
    async logout() {
      try {
        await request('POST', '/logout', {})
      } finally {
        clear()
      }
    },
  }
}
export const staff = session('STAFF')
export const guest = session('GUEST')
