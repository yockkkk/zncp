<script setup>
/**
 * 下拉刷新：对应小程序的 `enablePullDownRefresh` + `onPullDownRefresh` / `wx.stopPullDownRefresh`。
 *
 * 浏览器无原生下拉刷新，这里用 pointer 事件实现：
 * 仅当容器已滚到顶部且继续下拉时接管手势，位移超过阈值后松开触发 refresh。
 * 用 pointer 事件而非 touch 事件，是为了让桌面端展示时用鼠标也能演示该交互。
 */
import { ref } from 'vue'

const props = defineProps({
  disabled: { type: Boolean, default: false },
  /** 触发刷新的位移阈值（px） */
  threshold: { type: Number, default: 60 },
  /**
   * 刷新处理函数，需返回 Promise —— 用它而非 emit，是为了能真正 await 到刷新结束，
   * 从而让"正在刷新..."指示器在数据回来后才收起（emit 无返回值，无法等待父组件异步逻辑）。
   */
  handler: { type: Function, default: null }
})

const emit = defineEmits(['refresh'])

const el = ref(null)
const offset = ref(0)
const dragging = ref(false)
const refreshing = ref(false)
let startY = 0
let startX = 0
let axisLocked = '' // 'y' = 继续下拉手势；'x' = 让位给内层横向滚动

function onPointerDown(e) {
  if (props.disabled || refreshing.value) return
  if (!el.value || el.value.scrollTop > 0) return
  startY = e.clientY
  startX = e.clientX
  axisLocked = ''
  dragging.value = true
  // 注意：这里**不能** setPointerCapture —— 捕获后内层横向滚动容器
  // （如工作台的餐桌全景监控）的滑动手势会被本组件劫持，导致"看桌左右滑不动"
}

function onPointerMove(e) {
  if (!dragging.value) return
  const dy = e.clientY - startY
  const dx = e.clientX - startX

  // 手势轴向仲裁：位移超过 6px 后锁定轴向；横向占优时立刻让位，
  // 让内层横向 scroll-view 正常滑动，本组件不做任何拦截
  if (!axisLocked && (Math.abs(dx) > 6 || Math.abs(dy) > 6)) {
    axisLocked = Math.abs(dx) > Math.abs(dy) ? 'x' : 'y'
    if (axisLocked === 'x') {
      dragging.value = false
      offset.value = 0
      return
    }
  }
  if (axisLocked === 'x') return

  if (dy <= 0) {
    offset.value = 0
    return
  }
  // 阻尼：越拉越沉，避免生硬
  offset.value = Math.min(dy * 0.5, props.threshold * 1.6)
  if (offset.value > 0 && e.cancelable) {
    e.preventDefault()
  }
}

async function onPointerUp() {
  if (!dragging.value) return
  dragging.value = false
  if (offset.value >= props.threshold) {
    refreshing.value = true
    offset.value = props.threshold
    try {
      if (typeof props.handler === 'function') {
        await props.handler()
      }
      emit('refresh')
    } finally {
      refreshing.value = false
      offset.value = 0
    }
  } else {
    offset.value = 0
  }
}

/** 对应 wx.stopPullDownRefresh：手动结束刷新态 */
function stopPullDownRefresh() {
  refreshing.value = false
  offset.value = 0
}

defineExpose({ stopPullDownRefresh })
</script>

<template>
  <div
    ref="el"
    class="pull-refresh"
    @pointerdown="onPointerDown"
    @pointermove="onPointerMove"
    @pointerup="onPointerUp"
    @pointercancel="onPointerUp"
  >
    <div
      class="pull-refresh__indicator"
      :style="{ transform: `translateY(${offset}px)`, opacity: offset > 0 ? 1 : 0 }"
    >
      <span class="pull-refresh__spinner" :class="{ 'is-spinning': refreshing }" />
      <span>{{
        refreshing ? '正在刷新...' : offset >= props.threshold ? '松开刷新' : '下拉刷新'
      }}</span>
    </div>
    <div class="pull-refresh__body" :style="{ transform: `translateY(${offset}px)` }">
      <slot />
    </div>
  </div>
</template>

<style scoped>
.pull-refresh {
  position: relative;
  height: 100%;
  overflow-y: auto;
  overscroll-behavior: contain;
  -webkit-overflow-scrolling: touch;
  scrollbar-width: none;
}

.pull-refresh::-webkit-scrollbar {
  display: none;
}

.pull-refresh__indicator {
  position: absolute;
  top: 0;
  left: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  width: 100%;
  height: 60px;
  color: #94a3b8;
  font-size: 12px;
  transition: opacity 0.15s;
}

.pull-refresh__spinner {
  width: 12px;
  height: 12px;
  border: 2px solid rgba(148, 163, 184, 0.35);
  border-top-color: #38bdf8;
  border-radius: 50%;
}

.pull-refresh__spinner.is-spinning {
  animation: pull-spin 0.8s linear infinite;
}

.pull-refresh__body {
  transition: transform 0.18s ease-out;
}

@keyframes pull-spin {
  to {
    transform: rotate(360deg);
  }
}
</style>
