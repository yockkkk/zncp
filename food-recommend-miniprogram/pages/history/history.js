const api = require('../../utils/api')
const auth = require('../../utils/auth')

Page({
  data: {
    orders: [],
    orderCount: 0,
    servedCount: 0,
    totalOrderRevenue: '0.00',
    totalDishesServed: 0,
    loading: false,
    activeTab: 'mine', // 'mine' or 'all'
    waiterId: null
  },

  onShow() {
    const user = auth.checkSession()
    if (!user) {
      wx.reLaunch({
        url: '/pages/login/login'
      })
      return
    }
    const waiterId = user.userId || user.id || null
    this.setData({ waiterId })
    this.fetchOrders()
  },

  onPullDownRefresh() {
    this.fetchOrders().finally(() => {
      wx.stopPullDownRefresh()
    })
  },

  switchTab(e) {
    const tab = (e && e.currentTarget && e.currentTarget.dataset && e.currentTarget.dataset.tab) || 'mine'
    if (this.data.activeTab !== tab) {
      this.setData({ activeTab: tab })
      this.fetchOrders()
    }
  },

  async fetchOrders() {
    this.setData({ loading: true })
    try {
      let url = '/waiter/orders?limit=200'
      if (this.data.activeTab === 'mine' && this.data.waiterId) {
        url += `&waiterId=${this.data.waiterId}`
      }
      const res = await api.get(url)
      const orders = Array.isArray(res) ? res : []
      let totalRev = 0
      let totalDishes = 0
      let served = 0

      const enriched = orders.map((o) => {
        let formattedTime = ''
        if (o.createTime) {
          try {
            const d = new Date(o.createTime)
            if (!isNaN(d.getTime())) {
              formattedTime = `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
            }
          } catch (e) {}
        }

        let statusText = '待备菜'
        let statusClass = 'badge-warning'
        if (o.status === 'CONFIRMED') {
          statusText = '制作中'
          statusClass = 'badge-primary'
        } else if (o.status === 'SERVED') {
          statusText = '就餐中 · 菜品已上齐'
          statusClass = 'badge-success'
          served++
        } else if (o.status === 'COMPLETED') {
          statusText = '已完成 · 结账离店'
          statusClass = 'badge-completed'
          served++
        } else if (o.status === 'CANCELLED') {
          statusText = '已取消'
          statusClass = 'badge-muted'
        }

        const isServed = o.status === 'SERVED' || o.status === 'COMPLETED'
        const amt = parseFloat(o.totalAmount || 0)
        // 核心纠偏：只有已完成上菜（SERVED/COMPLETED）才计入累计营业额
        if (isServed && !isNaN(amt)) {
          totalRev += amt
        }

        const qty = parseInt(o.totalQuantity || (o.items ? o.items.length : 0), 10)
        // 只有已完成上菜（SERVED/COMPLETED）才计入服务菜品总份数
        if (isServed && !isNaN(qty)) {
          totalDishes += qty
        }

        return {
          ...o,
          _formattedTime: formattedTime,
          _statusText: statusText,
          _statusClass: statusClass
        }
      })

      this.setData({
        orders: enriched,
        orderCount: enriched.filter((x) => x.status !== 'CANCELLED').length,
        servedCount: served,
        totalDishesServed: totalDishes,
        totalOrderRevenue: totalRev.toFixed(2)
      })
    } catch (e) {
      console.error('加载堂食点单流水失败:', e)
    } finally {
      this.setData({ loading: false })
    }
  }
})
