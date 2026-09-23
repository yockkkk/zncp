<script setup>
/**
 * 自定义导航栏：替代小程序的 `navigationBarTitleText` / `navigationBarBackgroundColor` / `navigationBarTextStyle`。
 * 各页 json 里的导航配置（如 profile 用 #1a1a2e 深色底、review 用 #1e293b）由这里的 props 还原。
 */
const props = defineProps({
  title: { type: String, default: '' },
  /** 是否展示返回按钮（对应非 tab 页的默认返回行为） */
  showBack: { type: Boolean, default: false },
  /** 深色底 + 白字 */
  dark: { type: Boolean, default: false },
  /** 自定义背景色（覆盖 dark） */
  background: { type: String, default: '' }
})

const emit = defineEmits(['back'])
</script>

<template>
  <div
    class="app-navbar"
    :class="{ 'app-navbar--dark': props.dark }"
    :style="props.background ? { background: props.background } : undefined"
  >
    <div class="app-navbar__left">
      <button v-if="props.showBack" class="app-navbar__back" @click="emit('back')">‹</button>
      <slot name="left" />
    </div>
    <div class="app-navbar__title">{{ props.title }}</div>
    <div class="app-navbar__right">
      <slot name="right" />
    </div>
  </div>
</template>

<style scoped>
.app-navbar {
  display: flex;
  align-items: center;
  height: 44px;
  padding: 0 12px;
  background: #fff;
  color: #0f172a;
}

.app-navbar--dark {
  background: #1a1a2e;
  color: #fff;
}

.app-navbar__left,
.app-navbar__right {
  display: flex;
  flex: 0 0 56px;
  align-items: center;
  gap: 6px;
}

.app-navbar__right {
  justify-content: flex-end;
}

.app-navbar__back {
  color: inherit;
  font-size: 26px;
  line-height: 1;
}

.app-navbar__title {
  flex: 1;
  overflow: hidden;
  font-size: 16px;
  font-weight: 600;
  text-align: center;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
