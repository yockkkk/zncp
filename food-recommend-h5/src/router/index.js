import { createRouter, createWebHistory } from 'vue-router'

/**
 * 路由表。与小程序页面一一对应：
 *   /pages/login/login                          → /login
 *   /pages/dining/dining                        → /dining              （顾客）
 *   /pages/order-history/order-history          → /order-history       （顾客）
 *   /pages/review/review                        → /review              （顾客）
 *   /pages/index/index                          → /waiter/orders       （服务员 tabBar）
 *   /pages/voice-recommend/voice-recommend      → /waiter/voice-recommend
 *   /pages/history/history                      → /waiter/history      （服务员 tabBar）
 *   /pages/profile/profile                      → /waiter/profile      （服务员 tabBar）
 *
 * meta.role 用 'CUSTOMER' / 'WAITER' 区分身份域；`/` 由守卫按已登录身份重定向。
 */
const routes = [
  {
    path: '/login',
    name: 'login',
    component: () => import('../views/LoginView.vue'),
    meta: { title: '登录', public: true }
  },
  {
    path: '/',
    name: 'root',
    redirect: '/login'
  },
  // ===== 顾客端 =====
  {
    path: '/dining',
    name: 'dining',
    component: () => import('../views/DiningView.vue'),
    meta: { title: '点餐', role: 'CUSTOMER' }
  },
  {
    path: '/order-history',
    name: 'order-history',
    component: () => import('../views/OrderHistoryView.vue'),
    meta: { title: '消费记录', role: 'CUSTOMER' }
  },
  {
    path: '/review',
    name: 'review',
    component: () => import('../views/ReviewView.vue'),
    meta: { title: '就餐评价', role: 'CUSTOMER' }
  },
  // ===== 服务员端 =====
  {
    path: '/waiter/orders',
    name: 'waiter-orders',
    component: () => import('../views/WaiterOrdersView.vue'),
    meta: { title: '点单中心', role: 'WAITER', tab: true }
  },
  {
    path: '/waiter/voice-recommend',
    name: 'waiter-voice-recommend',
    component: () => import('../views/WaiterVoiceRecommendView.vue'),
    meta: { title: '代客语音点餐', role: 'WAITER' }
  },
  {
    path: '/waiter/history',
    name: 'waiter-history',
    component: () => import('../views/WaiterHistoryView.vue'),
    meta: { title: '我的记录', role: 'WAITER', tab: true }
  },
  {
    path: '/waiter/profile',
    name: 'waiter-profile',
    component: () => import('../views/WaiterProfileView.vue'),
    meta: { title: '个人中心', role: 'WAITER', tab: true }
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'not-found',
    component: () => import('../views/NotFoundView.vue')
  }
]

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes,
  scrollBehavior() {
    return { top: 0 }
  }
})

export default router
