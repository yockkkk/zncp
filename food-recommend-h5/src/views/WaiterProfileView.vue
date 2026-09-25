<script setup>
/**
 * 服务员个人中心 —— 对应小程序 pages/profile/profile.{js,wxml}。
 *
 * 转写要点：
 *  - GET /waiter/revenue 拉取营收/上齐桌单/服务菜品
 *  - PUT /waiter/profile {realName,phone} 改资料，同步写回 user 存储与鉴权 store
 *  - 退出登录：wx.showModal 确认 → logoutStaff() → reLaunch /login
 *  - 导航栏深色（profile.json #1a1a2e）；该页是 tabBar 页，底部预留 50px
 */
import { ref, onMounted } from 'vue'
import AppNavBar from '../components/AppNavBar.vue'
import { useAuthStore } from '../stores/auth'
import { getWaiterRevenue, updateWaiterProfile } from '../api/waiter'
import { setStaffUser } from '../platform/storage'
import { showToast, showModal, showLoading, hideLoading } from '../platform/overlay'
import { reLaunch } from '../platform/nav'
import '../styles/pages/profile/profile.css'

const auth = useAuthStore()

const userInfo = ref(auth.staffUser)
const editRealName = ref('')
const editPhone = ref('')
const servedOrders = ref(0)
const servedDishes = ref(0)
const revenue = ref('0.00')
const saving = ref(false)

async function fetchStats() {
  try {
    const revRes = await getWaiterRevenue()
    revenue.value = revRes.revenue !== undefined ? parseFloat(revRes.revenue).toFixed(2) : '0.00'
    servedOrders.value = revRes.servedOrders !== undefined ? revRes.servedOrders : 0
    servedDishes.value = revRes.servedDishes !== undefined ? revRes.servedDishes : 0
  } catch (e) {
    console.error('获取业绩数据失败:', e)
  }
}

function onRealNameInput(e) {
  editRealName.value = (e && e.target && e.target.value) || ''
}

function onPhoneInput(e) {
  let val = (e && e.target && e.target.value) || ''
  val = val.replace(/\D/g, '').slice(0, 11)
  editPhone.value = val
}

async function saveProfile() {
  const realName = editRealName.value.trim()
  const phone = editPhone.value.trim()

  if (!realName) {
    showToast({ title: '姓名不能为空', icon: 'none' })
    return
  }
  if (!phone) {
    showToast({ title: '手机号不能为空', icon: 'none' })
    return
  }
  if (phone.length !== 11) {
    showToast({ title: '手机号格式不正确', icon: 'none' })
    return
  }

  saving.value = true
  showLoading({ title: '保存中...' })

  try {
    const updatedUser = await updateWaiterProfile({ realName, phone })

    // 同步更新本地存储与响应式状态
    const user = {
      ...userInfo.value,
      realName: updatedUser.realName,
      phone: updatedUser.phone || ''
    }
    setStaffUser(user)
    auth.staffUser = user
    userInfo.value = user
    editRealName.value = user.realName
    editPhone.value = user.phone || ''

    showToast({ title: '保存成功', icon: 'success' })
  } catch (err) {
    showToast({ title: err.message || '保存失败', icon: 'none' })
  } finally {
    saving.value = false
    hideLoading()
  }
}

async function handleLogout() {
  const res = await showModal({ title: '提示', content: '确定要退出登录吗？' })
  if (res.confirm) {
    auth.logoutStaff()
    reLaunch('/pages/login/login')
  }
}

onMounted(() => {
  if (!auth.isStaffLoggedIn) {
    reLaunch('/pages/login/login')
    return
  }
  const user = auth.staffUser || {}
  userInfo.value = user
  editRealName.value = user.realName === '微信服务员' ? '' : user.realName || ''
  editPhone.value = user.phone || ''
  fetchStats()
})
</script>

<template>
  <div class="page-profile app-page">
    <AppNavBar title="个人中心" dark />
    <div class="profile-container">
      <!-- 用户卡片 -->
      <div class="user-card glass-card">
        <div class="avatar-area">
          <span class="avatar-emoji">👤</span>
        </div>
        <div class="user-details">
          <div class="name-row">
            <span class="real-name">{{ userInfo?.realName || '微信服务员' }}</span>
            <span class="role-badge">服务员</span>
          </div>
          <span class="username-label">账号: {{ userInfo?.username }}</span>
          <span class="phone-label">绑定手机: {{ userInfo?.phone || '未绑定' }}</span>
        </div>
      </div>

      <!-- 数据统计 -->
      <div class="stats-card glass-card">
        <div class="section-title">📊 我的服务业绩</div>
        <div class="stats-grid">
          <div class="stat-item">
            <span class="stat-value">{{ servedOrders }}</span>
            <span class="stat-label">已上齐桌单(单)</span>
          </div>
          <div class="stat-item border-left">
            <span class="stat-value">{{ servedDishes }}</span>
            <span class="stat-label">服务菜品(份)</span>
          </div>
          <div class="stat-item border-left">
            <span class="stat-value">¥{{ revenue }}</span>
            <span class="stat-label">累计出餐营业额</span>
          </div>
        </div>
        <div class="stats-subtip">以实际完成出餐上菜计入业绩统计</div>
      </div>

      <!-- 信息绑定/修改表单 -->
      <div class="edit-card glass-card">
        <div class="section-title">✍️ 完善/修改个人信息</div>

        <div class="input-group">
          <span class="input-label">真实姓名</span>
          <input
            class="profile-input"
            type="text"
            placeholder="请输入真实姓名"
            :value="editRealName"
            @input="onRealNameInput"
          />
        </div>

        <div class="input-group">
          <span class="input-label">绑定手机号</span>
          <input
            class="profile-input"
            type="tel"
            maxlength="11"
            placeholder="请输入11位手机号"
            :value="editPhone"
            @input="onPhoneInput"
          />
        </div>

        <button class="btn-save" :disabled="saving" @click="saveProfile">保存修改</button>
      </div>

      <!-- 退出登录按钮 -->
      <div class="logout-area">
        <button class="btn-logout" @click="handleLogout">退出登录</button>
      </div>
    </div>
  </div>
</template>

<style scoped>
/* 该页是 tabBar 页：底部为 50px TabBar 预留空间（0,3,0 覆盖 profile.css 的 .profile-container） */
.page-profile .profile-container {
  padding-bottom: 65px;
}
</style>
