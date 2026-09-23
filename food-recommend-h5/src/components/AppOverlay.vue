<script setup>
/**
 * 覆盖层：还原小程序的 wx.showToast / showLoading / showModal / showActionSheet。
 * 渲染在 `.phone-screen` 内，因此 `position: fixed` 会锚定到手机壳（见 shell.css 说明）。
 */
import { overlay, resolveDialog, resolveActionSheet } from '../platform/overlay'

const TOAST_ICONS = {
  success: '✓',
  error: '✕',
  loading: '◌',
  none: ''
}

function onDialogConfirm() {
  resolveDialog({ confirm: true, cancel: false })
}

function onDialogCancel() {
  resolveDialog({ confirm: false, cancel: true })
}

function onSheetCancel() {
  resolveActionSheet(-1)
}
</script>

<template>
  <!-- Toast -->
  <div v-if="overlay.toast" class="ov-toast" :class="{ 'ov-toast--plain': !overlay.toast.icon }">
    <div v-if="TOAST_ICONS[overlay.toast.icon]" class="ov-toast__icon">
      {{ TOAST_ICONS[overlay.toast.icon] }}
    </div>
    <div class="ov-toast__text">{{ overlay.toast.message }}</div>
  </div>

  <!-- Loading -->
  <div v-if="overlay.loading.visible" class="ov-mask ov-mask--transparent touch-lock">
    <div class="ov-loading">
      <div class="ov-loading__spinner" />
      <div class="ov-loading__text">{{ overlay.loading.title }}</div>
    </div>
  </div>

  <!-- Dialog (wx.showModal) -->
  <div v-if="overlay.dialog" class="ov-mask touch-lock" @click.self="onDialogCancel">
    <div class="ov-dialog">
      <div v-if="overlay.dialog.title" class="ov-dialog__title">{{ overlay.dialog.title }}</div>
      <div v-if="overlay.dialog.content" class="ov-dialog__content">
        {{ overlay.dialog.content }}
      </div>
      <div class="ov-dialog__actions">
        <button v-if="overlay.dialog.showCancel" class="ov-dialog__btn" @click="onDialogCancel">
          {{ overlay.dialog.cancelText }}
        </button>
        <button class="ov-dialog__btn ov-dialog__btn--primary" @click="onDialogConfirm">
          {{ overlay.dialog.confirmText }}
        </button>
      </div>
    </div>
  </div>

  <!-- ActionSheet (wx.showActionSheet) -->
  <div
    v-if="overlay.actionSheet"
    class="ov-mask ov-mask--bottom touch-lock"
    @click.self="onSheetCancel"
  >
    <div class="ov-sheet">
      <button
        v-for="(item, index) in overlay.actionSheet.itemList"
        :key="index"
        class="ov-sheet__item"
        @click="resolveActionSheet(index)"
      >
        {{ item }}
      </button>
      <button class="ov-sheet__item ov-sheet__item--cancel" @click="onSheetCancel">取消</button>
    </div>
  </div>
</template>

<style scoped>
.ov-mask {
  position: fixed;
  inset: 0;
  z-index: 9000;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(0, 0, 0, 0.55);
}

.ov-mask--transparent {
  background: transparent;
}

/* ===== Toast ===== */
.ov-toast {
  position: fixed;
  top: 50%;
  left: 50%;
  z-index: 9500;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  min-width: 112px;
  max-width: 260px;
  padding: 18px 20px;
  border-radius: 12px;
  background: rgba(15, 23, 42, 0.92);
  color: #f8fafc;
  text-align: center;
  transform: translate(-50%, -50%);
  pointer-events: none;
}

.ov-toast--plain {
  padding: 12px 16px;
}

.ov-toast__icon {
  font-size: 28px;
  line-height: 1;
}

.ov-toast__text {
  font-size: 13px;
  line-height: 1.4;
}

/* ===== Loading ===== */
.ov-loading {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  padding: 20px 24px;
  border-radius: 12px;
  background: rgba(15, 23, 42, 0.92);
  color: #f8fafc;
}

.ov-loading__spinner {
  width: 26px;
  height: 26px;
  border: 2px solid rgba(148, 163, 184, 0.35);
  border-top-color: #38bdf8;
  border-radius: 50%;
  animation: ov-spin 0.8s linear infinite;
}

.ov-loading__text {
  font-size: 13px;
}

@keyframes ov-spin {
  to {
    transform: rotate(360deg);
  }
}

/* ===== Dialog ===== */
.ov-dialog {
  width: 78%;
  max-width: 300px;
  padding: 20px 18px 8px;
  border-radius: 14px;
  background: #fff;
  text-align: center;
}

.ov-dialog__title {
  margin-bottom: 8px;
  color: #0f172a;
  font-size: 16px;
  font-weight: 600;
}

.ov-dialog__content {
  color: #475569;
  font-size: 14px;
  line-height: 1.6;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.ov-dialog__actions {
  display: flex;
  margin-top: 18px;
  border-top: 1px solid #e2e8f0;
}

.ov-dialog__btn {
  flex: 1;
  padding: 12px 0;
  color: #64748b;
  font-size: 15px;
  text-align: center;
}

.ov-dialog__btn--primary {
  color: #2563eb;
  font-weight: 600;
}

/* ===== ActionSheet ===== */
.ov-mask--bottom {
  align-items: flex-end;
}

.ov-sheet {
  width: 100%;
  padding: 8px;
  border-radius: 14px 14px 0 0;
  background: #f8fafc;
}

.ov-sheet__item {
  display: block;
  width: 100%;
  padding: 14px 0;
  margin-bottom: 6px;
  border-radius: 10px;
  background: #fff;
  color: #0f172a;
  font-size: 15px;
  text-align: center;
}

.ov-sheet__item--cancel {
  margin-bottom: 0;
  color: #64748b;
}
</style>
