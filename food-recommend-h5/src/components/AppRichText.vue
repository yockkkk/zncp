<script setup>
/**
 * rich-text 的 Web 等价物：小程序 `<rich-text nodes="{{html}}">` → `v-html`。
 *
 * 安全性：渲染内容均来自本项目自己的 `utils/mdParser`（已先做 HTML 转义、URL 仅放行
 * http/https，见 mdParser.js:31-43），不经手任何外部/用户原始 HTML，因此 `v-html` 是可控的。
 */
defineProps({
  /** 已转义的 HTML 字符串 */
  html: { type: String, default: '' }
})
</script>

<template>
  <div class="rich-text">
    <!--
      安全性说明：此处 HTML 全部来自本项目自己的 utils/mdParser —— 它在解析前先做整体
      HTML 转义（& < > " '），且链接/图片仅放行 http/https 协议，因此不存在注入面。
      不使用 v-html 就无法还原小程序的 rich-text 渲染效果。
    -->
    <!-- eslint-disable-next-line vue/no-v-html -->
    <div v-html="html" />
  </div>
</template>

<style scoped>
.rich-text {
  font-size: 13px;
  line-height: 1.65;
  overflow-wrap: anywhere;
  word-break: break-word;
}

.rich-text :deep(p) {
  margin: 0 0 6px;
}

.rich-text :deep(p:last-child) {
  margin-bottom: 0;
}

.rich-text :deep(img) {
  max-width: 100%;
  border-radius: 6px;
}

.rich-text :deep(a) {
  color: #38bdf8;
  text-decoration: underline;
}

.rich-text :deep(ul),
.rich-text :deep(ol) {
  margin: 0 0 6px;
  padding-left: 18px;
}

.rich-text :deep(hr) {
  height: 1px;
  border: 0;
  margin: 8px 0;
  background: rgba(148, 163, 184, 0.25);
}
</style>
