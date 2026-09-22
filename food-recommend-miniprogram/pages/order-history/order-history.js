const api = require('../../utils/api')
let customerIdentity = null
try {
  customerIdentity = require('../../utils/customerIdentity')
} catch (_e) {}

Page({
  data: {
    orders: [],
    loading: false,
    loaded: false,
    isEmpty: false,
    errorMsg: '',
    openid: '',
    storeId: '1'
  },

  async onLoad(options) {
    const storeId = (options && options.storeId) || wx.getStorageSync('storeId') || wx.getStorageSync('current_store_id') || '1'
    const openid = (options && options.openid) || wx.getStorageSync('customerOpenid') || ''
    this.setData({ storeId: String(storeId), openid })
    await this.fetchOrders()
  },

  onShow() {
    this.fetchOrders()
  },

  async onPullDownRefresh() {
    try {
      await this.fetchOrders(true)
    } finally {
      if (typeof wx.stopPullDownRefresh === 'function') {
        wx.stopPullDownRefresh()
      }
    }
  },

  /**
   * 拉取顾客历史消费账单
   * @param {boolean} isPullDown 是否下拉刷新触发
   */
  async fetchOrders(isPullDown = false) {
    if (!isPullDown) {
      this.setData({ loading: true, errorMsg: '' })
    }

    try {
      let openid = this.data.openid || wx.getStorageSync('customerOpenid')
      if (!openid && customerIdentity && typeof customerIdentity.resolveCustomerIdentity === 'function') {
        try {
          const identity = await customerIdentity.resolveCustomerIdentity()
          if (identity && identity.openid) {
            openid = identity.openid
            this.setData({ openid })
          }
        } catch (_errIdentity) {
          // ignore identity resolution error
        }
      }

      if (!openid) {
        this.setData({
          orders: [],
          loading: false,
          loaded: true,
          isEmpty: true,
          errorMsg: '未获取到顾客身份标识'
        })
        return
      }

      const storeId = this.data.storeId || wx.getStorageSync('storeId') || wx.getStorageSync('current_store_id') || '1'
      const queryUrl = `/customer/orders/history?openid=${encodeURIComponent(openid)}&storeId=${encodeURIComponent(storeId)}`

      const res = await api.get(queryUrl)
      const rawList = Array.isArray(res) ? res : []
      const orders = rawList.map((order) => this.formatOrder(order))

      this.setData({
        orders,
        loading: false,
        loaded: true,
        isEmpty: orders.length === 0,
        errorMsg: ''
      })
    } catch (err) {
      this.setData({
        orders: [],
        loading: false,
        loaded: true,
        isEmpty: true,
        errorMsg: (err && err.message) || '加载消费历史失败'
      })
      if (typeof wx.showToast === 'function') {
        wx.showToast({
          title: (err && err.message) || '网络连接超时，请重试',
          icon: 'none',
          duration: 2000
        })
      }
    }
  },

  /**
   * 格式化单个订单结构与展示字段
   */
  formatOrder(order) {
    if (!order || typeof order !== 'object') {
      return {}
    }

    const orderId = order.orderId || order.id || ''
    const batchNumber = order.batchNumber || null

    // 1. 桌号格式化
    const rawTable = String(order.tableNumber || (order.tableId ? `${order.tableId}` : '未定桌'))
    const tableNumber = rawTable.startsWith('#') ? rawTable : `#${rawTable}`
    const cleanTable = rawTable.startsWith('#') ? rawTable.substring(1) : rawTable
    const tableText = `桌号: ${cleanTable}`

    // 2. 就餐人数
    const partySize = Number(order.partySize) || 1
    const partySizeDesc = `${partySize}人`
    const partySizeText = `${partySize}人就餐`

    // 3. 时间格式化
    let formattedTime = order.createTime || ''
    if (order.createTime) {
      try {
        const d = new Date(order.createTime)
        if (!isNaN(d.getTime())) {
          const pad = (n) => String(n).padStart(2, '0')
          formattedTime = `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
        }
      } catch (_e) {
        // fallback to original string
      }
    }

    // 4. 总金额格式化
    const numAmount = Number(order.totalAmount || 0)
    const totalAmount = isNaN(numAmount) ? '0.00' : numAmount.toFixed(2)

    // 5. 状态映射与徽标属性
    const status = String(order.status || 'PENDING').toUpperCase()
    const paymentStatus = order.paymentStatus ? String(order.paymentStatus).toUpperCase() : ''
    let statusBadgeText = '制作中'
    let statusBadgeClass = 'badge-pending'
    let isCompleted = false
    let canReview = false
    let actionButtonText = ''

    if (paymentStatus === 'PAID' || status === 'PAID') {
      statusBadgeText = '已结账'
      statusBadgeClass = 'badge-completed'
      isCompleted = true
      canReview = true
    } else if (paymentStatus === 'ABNORMAL_CLEARED') {
      statusBadgeText = '异常清台挂账'
      statusBadgeClass = 'badge-danger'
    } else if (status === 'COMPLETED') {
      statusBadgeText = '已完成'
      statusBadgeClass = 'badge-success'
      isCompleted = true
      canReview = true
    } else if (status === 'SERVED') {
      statusBadgeText = '菜品已上齐'
      statusBadgeClass = 'badge-primary'
    } else if (status === 'CONFIRMED') {
      statusBadgeText = '制作中'
      statusBadgeClass = 'badge-info'
    } else if (status === 'PENDING') {
      statusBadgeText = '待接单'
      statusBadgeClass = 'badge-warning'
    } else if (status === 'CANCELLED') {
      statusBadgeText = '已取消'
      statusBadgeClass = 'badge-danger'
    }

    const localReviewed = typeof wx.getStorageSync === 'function' && Boolean(wx.getStorageSync(`reviewed_order_${orderId}`))
    const hasReviewed = Boolean(order.hasReviewed) || localReviewed
    if (canReview || isCompleted) {
      actionButtonText = hasReviewed ? '查看我的评价' : '评价本次就餐'
    }

    // 6. 菜品列表格式化
    const rawItems = Array.isArray(order.items) ? order.items : []
    const items = rawItems.map((dish) => {
      const unitPrice = Number(dish.price || 0)
      const quantity = Number(dish.quantity || 1)
      const subtotal = (unitPrice * quantity).toFixed(2)
      const name = dish.dishName || dish.name || '精选菜品'
      return {
        dishId: dish.dishId || dish.id,
        dishName: name,
        name,
        quantity,
        price: isNaN(unitPrice) ? '0.00' : unitPrice.toFixed(2),
        subtotal,
        imageUrl: dish.imageUrl || ''
      }
    })

    const totalDishCount = items.reduce((sum, item) => sum + item.quantity, 0)

    return {
      orderId,
      batchNumber,
      tableNumber,
      tableText,
      cleanTable,
      partySize,
      partySizeDesc,
      partySizeText,
      createTime: formattedTime,
      totalAmount,
      status,
      statusBadgeText,
      statusBadgeClass,
      isCompleted,
      canReview,
      hasReviewed,
      actionButtonText,
      paymentStatus,
      payMethod: order.payMethod || 'WECHAT',
      sessionId: order.sessionId || '',
      tableId: order.tableId || '',
      items,
      totalDishCount
    }
  },

  /**
   * 点击【评价本次就餐】
   */
  onTapReview(e) {
    const dataset = (e && e.currentTarget && e.currentTarget.dataset) || {}
    const orderId = dataset.orderId || ''
    const tableNumber = dataset.tableNumber || ''
    const sessionId = dataset.sessionId || ''

    // 查找并缓存当前选中的订单对象快照，供评价页面直接获取完整菜品清单
    const targetOrder = (this.data.orders || []).find((o) => String(o.orderId) === String(orderId))
    if (targetOrder && typeof wx.setStorageSync === 'function') {
      try {
        wx.setStorageSync('active_review_order', JSON.stringify(targetOrder))
        if (targetOrder.items) {
          wx.setStorageSync(`order_dishes_${orderId}`, targetOrder.items)
        }
      } catch (_err) {}
    }

    const storeId = this.data.storeId || '1'
    if (typeof wx.navigateTo === 'function') {
      wx.navigateTo({
        url: `/pages/review/review?mode=review&orderId=${encodeURIComponent(orderId)}&tableNumber=${encodeURIComponent(tableNumber)}&sessionId=${encodeURIComponent(sessionId)}&storeId=${encodeURIComponent(storeId)}`
      })
    }
    if (typeof wx.showToast === 'function') {
      wx.showToast({
        title: `评价通道开启中 (${tableNumber || orderId})`,
        icon: 'none',
        duration: 2000
      })
    }
  },

  onGoReview(e) {
    this.onTapReview(e)
  },

  /**
   * 异常清台挂账订单：顾客自主发起微信支付补缴结账
   */
  async onTapRepay(e) {
    const dataset = (e && e.currentTarget && e.currentTarget.dataset) || {}
    const orderId = dataset.orderId || ''
    let sessionId = dataset.sessionId || ''
    const tableNumber = dataset.tableNumber || '餐桌'
    const amount = dataset.amount || '0.00'

    if (!sessionId && orderId) {
      const match = (this.data.orders || []).find((o) => String(o.orderId) === String(orderId))
      if (match && match.sessionId) {
        sessionId = match.sessionId
      }
    }

    if (!sessionId && !orderId) {
      wx.showToast({ title: '无法获取订单关联标识', icon: 'none' })
      return
    }

    return new Promise((resolve) => {
      wx.showModal({
        title: '补缴就餐挂账',
        content: `餐桌【${tableNumber}】存在未结账单金额 ¥${amount}。是否确认通过微信支付完成补缴结账？`,
        confirmText: '微信支付',
        confirmColor: '#07c160',
        success: async (res) => {
          if (res.confirm) {
            if (typeof wx.showLoading === 'function') {
              wx.showLoading({ title: '正在微信支付...', mask: true })
            }
            try {
              const repayUrl = sessionId
                ? `/customer/session/${encodeURIComponent(sessionId)}/repay`
                : `/customer/order/${encodeURIComponent(orderId)}/repay`
              await api.post(repayUrl, {
                amount: Number(amount) || null,
                channel: 'WECHAT_ONLINE',
                operator: '顾客微信自主补缴',
                remark: `顾客从历史账单线上补缴订单 #${orderId}`
              })
              if (typeof wx.hideLoading === 'function') wx.hideLoading()
              if (typeof wx.showToast === 'function') {
                wx.showToast({ title: '补缴成功！感谢您的诚信', icon: 'success', duration: 2500 })
              }
              await this.fetchOrders()
              resolve(true)
            } catch (err) {
              if (typeof wx.hideLoading === 'function') wx.hideLoading()
              if (typeof wx.showToast === 'function') {
                wx.showToast({ title: (err && err.message) || '补缴支付失败，请重试', icon: 'none', duration: 2500 })
              }
              resolve(false)
            }
          } else {
            resolve(false)
          }
        },
        fail: () => resolve(false)
      })
    })
  },

  /**
   * 点击进行中订单【返回点单/结账】
   */
  onTapActiveOrderDining(e) {
    const dataset = (e && e.currentTarget && e.currentTarget.dataset) || {}
    const tableId = dataset.tableId || ''
    const sessionId = dataset.sessionId || ''
    const target = (this.data.orders || []).find((o) => String(o.sessionId) === String(sessionId))
    if (target && target.paymentStatus === 'ABNORMAL_CLEARED') {
      wx.showToast({ title: '该餐桌已清台，请点击上方按钮完成补缴', icon: 'none', duration: 2500 })
      return
    }
    const storeId = this.data.storeId || '1'
    wx.reLaunch({
      url: `/pages/dining/dining?storeId=${encodeURIComponent(storeId)}${tableId ? `&tableId=${encodeURIComponent(tableId)}` : ''}`
    })
  },

  /**
   * 点击【查看我的评价】
   */
  onTapViewReview(e) {
    const dataset = (e && e.currentTarget && e.currentTarget.dataset) || {}
    const orderId = dataset.orderId || ''
    const tableNumber = dataset.tableNumber || ''
    const sessionId = dataset.sessionId || ''

    const targetOrder = (this.data.orders || []).find((o) => String(o.orderId) === String(orderId))
    if (targetOrder && typeof wx.setStorageSync === 'function') {
      try {
        wx.setStorageSync('active_review_order', JSON.stringify(targetOrder))
        if (targetOrder.items) {
          wx.setStorageSync(`order_dishes_${orderId}`, targetOrder.items)
        }
      } catch (_err) {}
    }

    const storeId = this.data.storeId || '1'
    if (typeof wx.navigateTo === 'function') {
      wx.navigateTo({
        url: `/pages/review/review?mode=viewReview&orderId=${encodeURIComponent(orderId)}&tableNumber=${encodeURIComponent(tableNumber)}&sessionId=${encodeURIComponent(sessionId)}&storeId=${encodeURIComponent(storeId)}`
      })
    }
    if (typeof wx.showToast === 'function') {
      wx.showToast({
        title: `查看已提交评价 (${tableNumber || orderId})`,
        icon: 'none',
        duration: 2000
      })
    }
  },

  onViewReview(e) {
    this.onTapViewReview(e)
  },

  /**
   * 空状态点击【前往点餐】
   */
  goDining() {
    if (typeof wx.navigateBack === 'function') {
      wx.navigateBack({
        fail() {
          if (typeof wx.reLaunch === 'function') {
            wx.reLaunch({ url: '/pages/dining/dining' })
          }
        }
      })
    }
  }
})
