<script setup>
/**
 * 展示壳：375×812 固定逻辑画布 + 等比缩放。
 *
 * 之所以用固定画布而非响应式铺满：本项目 WXSS 的 px/rpx 分布极不均
 * （app.wxss / voice-recommend.wxss / history.wxss 近乎纯 px，而 dining / index 近乎纯 rpx），
 * 只有把画布固定在 375px（= 750rpx 设计稿宽）才能让两套单位比例同时正确。
 * `transform` 同时承担第二个职责：为后代建立包含块，使转换后 WXSS 里原有的
 * `position: fixed`（共 14 处）自动锚定到手机壳，无需改写为 absolute。
 */
import { ref, onMounted, onUnmounted, nextTick } from 'vue'

const DESIGN_WIDTH = 375
const DESIGN_HEIGHT = 812

const stageRef = ref(null)
const panelRef = ref(null)
const scale = ref(1)

let observer = null

function computeScale() {
  const stage = stageRef.value
  if (!stage) return

  const styles = getComputedStyle(stage)
  const padX = (parseFloat(styles.paddingLeft) || 0) + (parseFloat(styles.paddingRight) || 0)
  const padY = (parseFloat(styles.paddingTop) || 0) + (parseFloat(styles.paddingBottom) || 0)

  let availWidth = stage.clientWidth - padX
  const availHeight = stage.clientHeight - padY

  // 说明面板可见时需让出它的宽度与间距（窄屏下面板 display:none，offsetParent 为 null）
  const panel = panelRef.value
  if (panel && panel.offsetParent !== null) {
    const gap = (parseFloat(styles.columnGap) || parseFloat(styles.gap) || 0) + panel.offsetWidth
    availWidth -= gap
  }

  const next = Math.min(availWidth / DESIGN_WIDTH, availHeight / DESIGN_HEIGHT)
  scale.value = next > 0 && Number.isFinite(next) ? next : 1
}

onMounted(async () => {
  await nextTick()
  computeScale()
  if (typeof ResizeObserver !== 'undefined') {
    observer = new ResizeObserver(computeScale)
    if (stageRef.value) observer.observe(stageRef.value)
    if (panelRef.value) observer.observe(panelRef.value)
  }
  window.addEventListener('resize', computeScale)
})

onUnmounted(() => {
  if (observer) {
    observer.disconnect()
    observer = null
  }
  window.removeEventListener('resize', computeScale)
})

defineExpose({ computeScale })
</script>

<template>
  <div ref="stageRef" class="stage">
    <div class="screen-slot" :style="{ '--app-scale': scale }">
      <div class="phone-screen" :style="{ '--app-scale': scale }">
        <div class="phone-notch" />
        <slot />
      </div>
    </div>
    <div ref="panelRef" class="demo-panel">
      <slot name="panel" />
    </div>
  </div>
</template>
