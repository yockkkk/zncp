<template>
  <div class="staff-page">
    <div class="page-header">
      <div class="header-info">
        <h2 class="page-title">员工管理</h2>
        <span class="staff-count">共 {{ staff.length }} 名服务员</span>
      </div>
      <el-button type="primary" :icon="Plus" @click="openAdd">添加员工</el-button>
    </div>

    <!-- 顶部协同提示卡片 -->
    <el-alert
      type="info"
      :closable="false"
      show-icon
      title="服务员账号强联系说明"
      description="在此创建或维护的工号与密码由管理员全权设定，微信小程序端「员工/服务员」登录入口凭此工号与密码登录后直接进入点单与出餐工作台。"
      style="margin-bottom: 20px"
    />

    <!-- 空状态 -->
    <el-empty v-if="!loading && staff.length === 0" description="暂无员工，点击上方按钮添加" />

    <!-- 员工表格 -->
    <el-table v-else v-loading="loading" :data="staff" stripe row-key="id" style="width: 100%">
      <el-table-column type="index" label="#" width="60" />
      <el-table-column prop="username" label="工号/用户名" min-width="130">
        <template #default="{ row }">
          <span style="font-weight: 600; color: #303133">{{ row.username }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="realName" label="姓名" min-width="130">
        <template #default="{ row }">
          <span>{{ formatRealName(row) }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="phone" label="手机号" min-width="140">
        <template #default="{ row }">{{ row.phone || '未填写' }}</template>
      </el-table-column>
      <el-table-column prop="role" label="角色" width="100">
        <template #default="{ row }">
          <el-tag :type="row.role === 'OWNER' ? 'warning' : 'info'" size="small" effect="plain">
            {{ row.role === 'OWNER' ? '管理员' : '服务员' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="row.status === 1 ? 'success' : 'danger'" size="small">
            {{ row.status === 1 ? '正常' : '已禁用' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="createTime" label="创建时间" min-width="170" />
      <el-table-column label="操作" width="280" fixed="right">
        <template #default="{ row }">
          <el-button size="small" type="primary" plain @click="openEdit(row)"> 编辑 </el-button>
          <el-button size="small" type="warning" plain @click="openResetPwd(row)">
            重置密码
          </el-button>
          <el-button
            size="small"
            :type="row.status === 1 ? 'info' : 'success'"
            plain
            @click="toggleStatus(row)"
          >
            {{ row.status === 1 ? '禁用' : '启用' }}
          </el-button>
          <el-popconfirm title="确定删除该员工？" @confirm="doDelete(row.id)">
            <template #reference>
              <el-button size="small" type="danger" plain>删除</el-button>
            </template>
          </el-popconfirm>
        </template>
      </el-table-column>
    </el-table>

    <!-- 添加对话框 -->
    <el-dialog v-model="dialogVisible" title="添加员工" width="500px" destroy-on-close>
      <div style="margin-bottom: 16px; font-size: 13px; color: #606266">
        💡 管理员设定工号与初始密码后，服务员可在小程序直接以此登录工作台。
      </div>
      <el-form ref="formRef" :model="form" :rules="formRules" label-width="90px" status-icon>
        <el-form-item label="工号/账号" prop="username">
          <el-input
            v-model="form.username"
            placeholder="如 waiter1, waiter2"
            maxlength="20"
            show-word-limit
          />
        </el-form-item>
        <el-form-item label="登录密码" prop="password">
          <el-input
            v-model="form.password"
            type="password"
            placeholder="如 123456 (至少6位)"
            show-password
          />
        </el-form-item>
        <el-form-item label="真实姓名" prop="realName">
          <el-input v-model="form.realName" placeholder="如 服务员小张" />
        </el-form-item>
        <el-form-item label="手机号" prop="phone">
          <el-input v-model="form.phone" placeholder="选填，如 13800000000" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="doSave">确认添加</el-button>
      </template>
    </el-dialog>

    <!-- 编辑员工资料对话框 -->
    <el-dialog v-model="editDialogVisible" title="编辑员工信息" width="480px" destroy-on-close>
      <el-form ref="editFormRef" :model="editForm" :rules="editRules" label-width="90px">
        <el-form-item label="工号/账号">
          <el-input :model-value="editForm.username" disabled />
        </el-form-item>
        <el-form-item label="真实姓名" prop="realName">
          <el-input v-model="editForm.realName" placeholder="如 服务员阿强" />
        </el-form-item>
        <el-form-item label="手机号" prop="phone">
          <el-input v-model="editForm.phone" placeholder="选填" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="doUpdate">保存修改</el-button>
      </template>
    </el-dialog>

    <!-- 重置密码对话框 -->
    <el-dialog
      v-model="resetPwdDialogVisible"
      title="重置服务员密码"
      width="460px"
      destroy-on-close
    >
      <div style="margin-bottom: 16px; font-size: 13px; color: #606266">
        重置员工「{{ resetPwdStaff?.username }} ({{
          formatRealName(resetPwdStaff || {})
        }})」的登录密码。
      </div>
      <el-form label-width="90px">
        <el-form-item label="新密码" required>
          <el-input
            v-model="resetPwdValue"
            type="password"
            placeholder="请输入新密码（至少6位）"
            show-password
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="resetPwdDialogVisible = false">取消</el-button>
        <el-button type="warning" :loading="saving" @click="doResetPwd">确认重置</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted, reactive } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'
import api from '../api'

const loading = ref(false)
const saving = ref(false)
const staff = ref([])

// 添加员工
const dialogVisible = ref(false)
const formRef = ref(null)
const form = reactive({ username: '', password: '', realName: '', phone: '' })
const formRules = {
  username: [
    { required: true, message: '请输入工号/用户名', trigger: 'blur' },
    { min: 3, max: 20, message: '工号长度3-20个字符', trigger: 'blur' }
  ],
  password: [
    { required: true, message: '请输入初始密码', trigger: 'blur' },
    { min: 6, message: '密码至少6位', trigger: 'blur' }
  ],
  realName: [{ required: true, message: '请输入姓名', trigger: 'blur' }]
}

// 编辑员工
const editDialogVisible = ref(false)
const editFormRef = ref(null)
const editForm = reactive({ id: null, username: '', realName: '', phone: '' })
const editRules = {
  realName: [{ required: true, message: '请输入姓名', trigger: 'blur' }]
}

// 重置密码
const resetPwdDialogVisible = ref(false)
const resetPwdStaff = ref(null)
const resetPwdValue = ref('123456')

function formatRealName(row) {
  if (!row || !row.realName) return '未命名'
  if (row.realName.startsWith('enc:v1:')) {
    return row.username && !row.username.startsWith('wx_') ? `服务员 (${row.username})` : '服务员'
  }
  return row.realName
}

async function fetchStaff() {
  loading.value = true
  try {
    const res = await api.get('/owner/staff')
    staff.value = res.data || []
  } catch (e) {
    /* handled */
  } finally {
    loading.value = false
  }
}

function openAdd() {
  form.username = ''
  form.password = '123456'
  form.realName = ''
  form.phone = ''
  dialogVisible.value = true
}

async function doSave() {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  saving.value = true
  try {
    await api.post('/owner/staff', { ...form })
    ElMessage.success('员工创建成功，可在小程序端登录工作台')
    dialogVisible.value = false
    fetchStaff()
  } catch (e) {
    /* handled */
  } finally {
    saving.value = false
  }
}

function openEdit(row) {
  editForm.id = row.id
  editForm.username = row.username
  editForm.realName = formatRealName(row)
  editForm.phone = row.phone || ''
  editDialogVisible.value = true
}

async function doUpdate() {
  const valid = await editFormRef.value?.validate().catch(() => false)
  if (!valid) return
  saving.value = true
  try {
    await api.put(`/owner/staff/${editForm.id}`, {
      realName: editForm.realName,
      phone: editForm.phone
    })
    ElMessage.success('员工信息更新成功')
    editDialogVisible.value = false
    fetchStaff()
  } catch (e) {
    /* handled */
  } finally {
    saving.value = false
  }
}

function openResetPwd(row) {
  resetPwdStaff.value = row
  resetPwdValue.value = '123456'
  resetPwdDialogVisible.value = true
}

async function doResetPwd() {
  if (!resetPwdValue.value || resetPwdValue.value.trim().length < 6) {
    ElMessage.warning('密码长度至少需要6位')
    return
  }
  saving.value = true
  try {
    await api.put(`/owner/staff/${resetPwdStaff.value.id}/password`, {
      password: resetPwdValue.value.trim()
    })
    ElMessage.success(`员工「${resetPwdStaff.value.username}」密码已重置为：${resetPwdValue.value}`)
    resetPwdDialogVisible.value = false
  } catch (e) {
    /* handled */
  } finally {
    saving.value = false
  }
}

async function toggleStatus(row) {
  const newStatus = row.status === 1 ? 0 : 1
  const action = newStatus === 1 ? '启用' : '禁用'
  try {
    await ElMessageBox.confirm(
      `确定要${action}员工「${formatRealName(row)}」吗？`,
      `${action}确认`,
      {
        confirmButtonText: `确认${action}`,
        cancelButtonText: '取消',
        type: 'warning'
      }
    )
    await api.put(`/owner/staff/${row.id}/status`, { status: newStatus })
    row.status = newStatus
    ElMessage.success(`已${action}`)
  } catch (e) {
    if (e !== 'cancel') {
      /* API error handled by interceptor */
    }
  }
}

async function doDelete(id) {
  try {
    await api.delete(`/owner/staff/${id}`)
    ElMessage.success('删除成功')
    fetchStaff()
  } catch (e) {
    /* handled */
  }
}

onMounted(fetchStaff)
</script>

<style scoped>
.staff-page {
  width: 100%;
}
.page-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
}
.header-info {
  display: flex;
  align-items: baseline;
  gap: 12px;
}
.page-title {
  font-size: 20px;
  margin: 0;
  font-weight: 600;
}
.staff-count {
  font-size: 13px;
  color: #909399;
}
</style>
