<script setup>
/**
 * 底部 TabBar：对应 app.json 的 tabBar（点单中心 / 我的记录 / 个人中心）。
 * 图标沿用小程序 `images/` 下的原始 PNG，保持观感一致。
 * 仅在 /waiter/* 三个主页面显示 —— 顾客的 dining 在小程序里不属于 tabBar 页，故不显示。
 */
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import iconList from '../assets/tabbar/list.png'
import iconListActive from '../assets/tabbar/list-active.png'
import iconUser from '../assets/tabbar/user.png'
import iconUserActive from '../assets/tabbar/user-active.png'

const route = useRoute()
const router = useRouter()

const TABS = [
  { path: '/waiter/orders', text: '点单中心', icon: iconList, activeIcon: iconListActive },
  { path: '/waiter/history', text: '我的记录', icon: iconList, activeIcon: iconListActive },
  { path: '/waiter/profile', text: '个人中心', icon: iconUser, activeIcon: iconUserActive }
]

const activePath = computed(() => route.path)

function go(path) {
  if (path !== activePath.value) {
    router.push(path)
  }
}
</script>

<template>
  <nav class="app-tabbar">
    <button
      v-for="tab in TABS"
      :key="tab.path"
      class="app-tabbar__item"
      :class="{ 'is-active': tab.path === activePath }"
      @click="go(tab.path)"
    >
      <img
        class="app-tabbar__icon"
        :src="tab.path === activePath ? tab.activeIcon : tab.icon"
        alt=""
      />
      <span class="app-tabbar__text">{{ tab.text }}</span>
    </button>
  </nav>
</template>

<style scoped>
.app-tabbar {
  position: fixed;
  bottom: 0;
  left: 0;
  z-index: 800;
  display: flex;
  width: 100%;
  height: 50px;
  padding-bottom: env(safe-area-inset-bottom);
  border-top: 1px solid #e2e8f0;
  background: #fff;
}

.app-tabbar__item {
  display: flex;
  flex: 1;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 2px;
  color: #999;
}

.app-tabbar__item.is-active {
  color: #409eff;
}

.app-tabbar__icon {
  width: 20px;
  height: 20px;
}

.app-tabbar__text {
  font-size: 11px;
  line-height: 1;
}
</style>
