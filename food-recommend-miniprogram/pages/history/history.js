const api = require('../../utils/api')
const auth = require('../../utils/auth')

Page({
  data: {
    orders: [],
    orderCount: 0,
    servedCount: 0,
    totalOrderRevenue: '0.00',
    totalDishesServed: 0,
    loading: false
  },

  onShow() {
    const user = auth.checkSession()
    if (!user) {
      wx.reLaunch({
        url: '/pages/login/login'
      })
      return
    }
    this.fetchOrders()
  },

  onPullDownRefresh() {
    this.fetchOrders().finally(() => {
      wx.stopPullDownRefresh()
    })
  },

  async fetchOrders() {
    this.setData({ loading: true })
    try {
      const res = await api.get('/waiter/orders')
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

        let statusText = '待接单'
        let statusClass = 'badge-warning'
        if (o.status === 'CONFIRMED') {
          statusText = '制作中'
          statusClass = 'badge-primary'
        } else if (o.status === 'SERVED') {
          statusText = '已上菜'
          statusClass = 'badge-success'
          served++
        } else if (o.status === 'CANCELLED') {
          statusText = '已取消'
          statusClass = 'badge-muted'
        }

        const amt = parseFloat(o.totalAmount || 0)
        if (o.status !== 'CANCELLED' && !isNaN(amt)) {
          totalRev += amt
        }

        const qty = parseInt(o.totalQuantity || (o.items ? o.items.length : 0), 10)
        if (o.status !== 'CANCELLED' && !isNaN(qty)) {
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
