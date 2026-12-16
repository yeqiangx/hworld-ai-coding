import { createApp, h } from 'vue'
import { createRouter, createWebHashHistory, RouterView } from 'vue-router'
import { staff, guest } from './api'
import './base.css'

const router = createRouter({
  history: createWebHashHistory(),
  routes: [
    { path: '/admin', component: () => import('./admin/Admin.vue') },
    { path: '/:pathMatch(.*)*', component: () => import('./guest/Guest.vue') },
  ],
  scrollBehavior: (_, __, saved) => saved || { top: 0 },
})
router.beforeEach(async (to) => {
  const desk = to.path === '/admin'
  document.title = '栖序 QIXU · ' + (desk ? '前台工作台' : '酒店预订')
  const session = desk ? staff : guest
  try {
    await session.restore()
  } catch {
    /* Expired sessions return to sign-in. */
  }
})
createApp({ render: () => h(RouterView) })
  .use(router)
  .mount('#app')
