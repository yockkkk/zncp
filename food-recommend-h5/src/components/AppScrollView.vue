<script setup>
/**
 * scroll-view 的 Web 等价物。
 *
 * 小程序的 `scroll-view` 自带 `scroll-y` / `scroll-x` / `scroll-into-view` 等能力，
 * 浏览器没有对应标签，这里用一个 div + base.css 里的 `.scroll-view` 样式还原，
 * 并把 `scroll-into-view` 转成对目标 id 的 `scrollIntoView`
 * （原 dining.wxml:66/1110、index.wxml:268/313 用到）。
 *
 * 说明：小程序 `scroll-x` 配合 `enable-flex` 才启用 flex，本项目所有横向 scroll-view
 * 都按横向排列使用，因此统一按 flex 处理（见 base.css 的 `.scroll-view.scroll-x`）。
 */
import { ref, watch, nextTick } from 'vue'

const props = defineProps({
  /** 滚动方向：'y' 纵向、'x' 横向 */
  direction: { type: String, default: 'y' },
  /** 对应 scroll-into-view：目标元素 id */
  intoView: { type: String, default: '' }
})

const el = ref(null)

async function scrollToTarget(id) {
  if (!id || !el.value) return
  await nextTick()
  const target = el.value.querySelector(`[id="${id}"]`)
  if (target && typeof target.scrollIntoView === 'function') {
    target.scrollIntoView({ block: 'start', inline: 'start', behavior: 'smooth' })
  }
}

watch(() => props.intoView, scrollToTarget)

/**
 * 桌面演示可用性：纯横向滚动容器（餐桌全景监控、横向 chips）用鼠标滚轮默认滚不动，
 * 这里把纵向滚轮增量映射为横向滚动。先 preventDefault 再改 scrollLeft，
 * 避免与浏览器自身的"纵向滚轮转横向"行为叠加导致速度翻倍。
 */
function onWheel(e) {
  if (props.direction !== 'x' || !el.value) return
  if (el.value.scrollWidth <= el.value.clientWidth) return
  if (Math.abs(e.deltaY) > Math.abs(e.deltaX)) {
    e.preventDefault()
    el.value.scrollLeft += e.deltaY
  }
}

function scrollToTop() {
  if (el.value) el.value.scrollTop = 0
}

defineExpose({ scrollToTop, el })
</script>

<template>
  <div
    ref="el"
    class="scroll-view"
    :class="props.direction === 'x' ? 'scroll-x' : 'scroll-y'"
    @wheel="onWheel"
  >
    <slot />
  </div>
</template>
