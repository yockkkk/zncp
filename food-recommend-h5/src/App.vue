<script setup>
/**
 * 应用外壳：展示壳（手机壳 + 说明面板）内承载路由视图与全局覆盖层。
 *
 * 结构要点：路由视图、底部 TabBar、覆盖层都渲染在 `.phone-screen` 内，
 * 因此它们的 `position: fixed` 会锚定到手机壳而不是浏览器窗口（见 shell.css 说明）。
 */
import { useRoute } from 'vue-router'
import PhoneFrame from './components/PhoneFrame.vue'
import AppTabBar from './components/AppTabBar.vue'
import AppOverlay from './components/AppOverlay.vue'
import DemoPanel from './components/DemoPanel.vue'

const route = useRoute()
</script>

<template>
  <PhoneFrame>
    <router-view />
    <!-- tabBar 仅在服务员三个主页面显示，与 app.json 的 tabBar 配置一致 -->
    <AppTabBar v-if="route.meta.tab" />
    <AppOverlay />

    <template #panel>
      <DemoPanel />
    </template>
  </PhoneFrame>
</template>
