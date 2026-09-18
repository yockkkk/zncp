<template>
  <div class="login-container">
    <!-- 左侧品牌区 -->
    <div class="login-left">
      <div class="left-overlay"></div>
      <div class="left-content">
        <div class="brand-icon">
          <svg viewBox="0 0 80 80" width="80" height="80">
            <circle
              cx="40"
              cy="40"
              r="38"
              fill="none"
              stroke="rgba(255,255,255,0.4)"
              stroke-width="2"
            />
            <path
              d="M25 35 Q40 15 55 35 Q60 45 50 55 Q40 65 30 55 Q20 45 25 35Z"
              fill="rgba(255,255,255,0.9)"
            />
            <circle cx="40" cy="38" r="8" fill="#409eff" />
            <line
              x1="30"
              y1="55"
              x2="25"
              y2="65"
              stroke="#fff"
              stroke-width="2.5"
              stroke-linecap="round"
            />
            <line
              x1="50"
              y1="55"
              x2="55"
              y2="65"
              stroke="#fff"
              stroke-width="2.5"
              stroke-linecap="round"
            />
          </svg>
        </div>
        <h1 class="brand-title">智味AI</h1>
        <p class="brand-desc">
          多智能体协同的餐饮个性化推荐系统<br />
          大模型多智能体协同，多模态特征融合匹配
        </p>
        <div class="brand-features">
          <div class="feature-item"><span class="feature-dot"></span>5 Agent 多智能体协同决策</div>
          <div class="feature-item">
            <span class="feature-dot"></span>顾客自主点餐 · AI 专属配餐推荐
          </div>
          <div class="feature-item">
            <span class="feature-dot"></span>全流程出餐履约 · 数字化营收对账
          </div>
        </div>
      </div>
      <div class="left-bottom-text">© 2026 Smart F&B Recommendation · AI Driven</div>
    </div>

    <!-- 右侧表单区 -->
    <div class="login-right">
      <div class="login-form-wrapper">
        <div class="form-header">
          <h2 class="form-title">欢迎回来</h2>
          <p class="form-subtitle">登录您的账号以继续</p>
        </div>

        <!-- 密码登录表单 -->
        <el-form ref="pwdFormRef" :model="pwdForm" :rules="pwdRules" size="large">
          <el-form-item prop="username">
            <el-input
              v-model="pwdForm.username"
              placeholder="请输入用户名"
              :prefix-icon="User"
              clearable
            />
          </el-form-item>
          <el-form-item prop="password">
            <el-input
              v-model="pwdForm.password"
              type="password"
              placeholder="请输入密码"
              :prefix-icon="Lock"
              show-password
              @keyup.enter="handlePwdLogin"
            />
          </el-form-item>

          <!-- 智能验证码 -->
          <el-form-item prop="captcha">
            <SmartCaptcha ref="captchaRef" @verify="onCaptchaVerify" />
          </el-form-item>

          <el-form-item>
            <el-button
              type="primary"
              :loading="loading"
              :disabled="!captchaOk"
              class="submit-btn"
              @click="handlePwdLogin"
              >登 录</el-button
            >
          </el-form-item>
        </el-form>

        <div class="form-footer"></div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { User, Lock } from '@element-plus/icons-vue'
import SmartCaptcha from '../components/SmartCaptcha.vue'
import api from '../api'
import { useAuthStore } from '../stores/auth'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()

const loading = ref(false)
const captchaOk = ref(false)
const captchaRef = ref(null)

// 密码登录表单
const pwdForm = reactive({ username: '', password: '' })
const pwdRules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

function onCaptchaVerify(passed) {
  captchaOk.value = passed
}

async function handlePwdLogin() {
  if (!pwdForm.username || !pwdForm.password) {
    ElMessage.warning('请输入用户名和密码')
    return
  }
  if (!captchaOk.value) {
    ElMessage.warning('请先完成滑块验证')
    return
  }
  await doLogin(pwdForm.username, pwdForm.password)
}

async function doLogin(username, password) {
  loading.value = true
  try {
    const res = await api.post('/auth/login', { username, password })
    auth.setAuth(res.data.token, res.data)
    ElMessage.success('登录成功，欢迎回来！')
    router.push(resolveRedirect())
  } catch (e) {
    // 登录失败：重置验证码
    captchaOk.value = false
    if (captchaRef.value) captchaRef.value.reset()
  } finally {
    loading.value = false
  }
}

/**
 * 只接受站内绝对路径，拒绝 //evil.com、http(s):// 等开放重定向。
 */
function resolveRedirect() {
  let target = route.query.redirect
  if (typeof target === 'string') {
    const base = import.meta.env.BASE_URL || '/'
    if (base !== '/' && target.startsWith(base)) {
      target = '/' + target.slice(base.length)
    }
    if (/^\/[^/\\]/.test(target) && target !== '/login') {
      return target
    }
  }
  return auth.getDefaultPath()
}
</script>

<style scoped>
.login-container {
  display: flex;
  min-height: 100vh;
}
/* ========== 左侧品牌区 ========== */
.login-left {
  flex: 1;
  position: relative;
  background: linear-gradient(135deg, #1a1a2e 0%, #16213e 40%, #0f3460 100%);
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  min-width: 420px;
}
.left-overlay {
  position: absolute;
  inset: 0;
  background:
    radial-gradient(circle at 20% 30%, rgba(64, 158, 255, 0.15) 0%, transparent 50%),
    radial-gradient(circle at 80% 70%, rgba(103, 194, 58, 0.1) 0%, transparent 50%);
}
.left-content {
  position: relative;
  z-index: 1;
  text-align: center;
  padding: 40px;
  max-width: 460px;
}
.brand-icon {
  margin-bottom: 28px;
}
.brand-title {
  font-size: 28px;
  font-weight: 700;
  color: #fff;
  margin: 0 0 16px;
  letter-spacing: 2px;
}
.brand-desc {
  font-size: 15px;
  color: rgba(255, 255, 255, 0.65);
  line-height: 1.8;
  margin: 0 0 40px;
}
.brand-features {
  text-align: left;
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.feature-item {
  color: rgba(255, 255, 255, 0.75);
  font-size: 14px;
  display: flex;
  align-items: center;
  gap: 10px;
}
.feature-dot {
  width: 6px;
  height: 6px;
  background: #409eff;
  border-radius: 50%;
  flex-shrink: 0;
}
.left-bottom-text {
  position: absolute;
  bottom: 24px;
  left: 0;
  right: 0;
  text-align: center;
  color: rgba(255, 255, 255, 0.3);
  font-size: 12px;
}
/* ========== 右侧表单区 ========== */
.login-right {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #f8f9fb;
  min-width: 400px;
}
.login-form-wrapper {
  width: 400px;
  padding: 48px 40px;
  background: #fff;
  border-radius: 16px;
  box-shadow: 0 4px 24px rgba(0, 0, 0, 0.06);
}
.form-header {
  text-align: center;
  margin-bottom: 32px;
}
.form-title {
  font-size: 26px;
  font-weight: 700;
  color: #1a1a2e;
  margin: 0 0 8px;
}
.form-subtitle {
  font-size: 14px;
  color: #909399;
  margin: 0;
}

/* 表单 */
.submit-btn {
  width: 100%;
  height: 44px;
  font-size: 16px;
  letter-spacing: 4px;
  border-radius: 8px;
}

.form-footer {
  text-align: center;
  margin-top: 24px;
  font-size: 12px;
  color: #c0c4cc;
}

/* 响应式 */
@media (max-width: 860px) {
  .login-left {
    display: none;
  }
  .login-right {
    min-width: auto;
    padding: 20px;
  }
  .login-form-wrapper {
    width: 100%;
    max-width: 400px;
  }
}
</style>
