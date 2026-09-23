const api = require('../../utils/api')
let customerIdentity = null
try {
  customerIdentity = require('../../utils/customerIdentity')
} catch (_e) {}

const POSITIVE_TAG_PRESETS = ['鲜嫩多汁', '份量十足', '热气腾腾', '咸淡适中', '麻辣过瘾']
const NEGATIVE_TAG_PRESETS = ['偏咸', '偏油', '份量偏少', '温度不够/温吞', '肉质发柴']

const KNOWN_NEGATIVE_TAGS = [
  '偏咸', '偏油', '份量偏少', '温度不够/温吞', '肉质发柴', '调味欠佳', '口感柴老',
  '偏淡', '偏甜', '偏酸', '油腻发闷', '夹生不熟', '过辣难咽', '辣味不足',
  '菜品放凉', '火候过大', '欠火候', '食材不新鲜', '鱼肉发腥', '难吃', '味道怪'
]

const KNOWN_POSITIVE_TAGS = [
  '鲜嫩多汁', '份量十足', '热气腾腾', '咸淡适中', '麻辣过瘾', '香浓郁',
  '酸甜适中', '肉质鲜嫩', '酥脆爽口', '清爽不腻', '软糯可口', '劲道有嚼劲',
  '辣度适中', '份量充足', '温热适口', '食材新鲜'
]

const RATING_TEXTS = {
  0: '待打分',
  1: '非常不满意',
  2: '不满意',
  3: '一般',
  4: '满意',
  5: '非常满意'
}

Page({
  data: {
    mode: 'review', // 'review' (可交互评价) | 'viewReview' (只读查看我的评价)
    orderId: '',
    tableNumber: '',
    partySize: 1,
    partySizeDesc: '1人就餐',
    storeId: '1',
    sessionId: '',
    openid: '',
    createTime: '',
    totalAmount: '0.00',
    overallRating: 0,
    overallRatingText: '点击星星或选择标签评分',
    serviceRating: 0,
    serviceRatingText: '点击星星评分',
    userManuallyOverallRated: false,
    userManuallyServiceRated: false,
    items: [],
    overallComment: '',
    commentLength: 0,
    maxCommentLength: 200,
    submitting: false,
    loading: false,
    loaded: false,
    hasSubmitted: false,
    stars: [1, 2, 3, 4, 5]
  },

  isNegativeTag(tag, item) {
    if (!tag) return false
    if (item && item.negativeTags && item.negativeTags.includes(tag)) return true
    if (NEGATIVE_TAG_PRESETS.includes(tag)) return true
    return KNOWN_NEGATIVE_TAGS.includes(tag)
  },

  isPositiveTag(tag, item) {
    if (!tag) return false
    if (item && item.positiveTags && item.positiveTags.includes(tag)) return true
    if (POSITIVE_TAG_PRESETS.includes(tag)) return true
    return KNOWN_POSITIVE_TAGS.includes(tag)
  },

  async onLoad(options) {
    const mode = (options && options.mode) || 'review'
    const orderId = (options && options.orderId) || ''
    const rawTable = (options && options.tableNumber) || ''
    const tableNumber = rawTable ? decodeURIComponent(rawTable) : ''
    const storeId = (options && options.storeId) || wx.getStorageSync('storeId') || '1'
    let openid = (options && options.openid) || wx.getStorageSync('customerOpenid') || ''

    if (!openid && customerIdentity && typeof customerIdentity.resolveCustomerIdentity === 'function') {
      try {
        const idObj = await customerIdentity.resolveCustomerIdentity()
        if (idObj && idObj.openid) openid = idObj.openid
      } catch (_e) {}
    }

    this.setData({
      mode,
      orderId: String(orderId),
      tableNumber,
      storeId: String(storeId),
      openid
    })

    if (mode === 'viewReview' && typeof wx.setNavigationBarTitle === 'function') {
      wx.setNavigationBarTitle({ title: '我的就餐评价' })
    }

    await this.initOrderData()
  },

  /**
   * 初始化订单与菜品数据
   */
  async initOrderData() {
    this.setData({ loading: true })
    try {
      let order = null

      // 1. 尝试从本地持久化缓存读取前序传递的活动订单快照
      if (typeof wx.getStorageSync === 'function') {
        const cached = wx.getStorageSync('active_review_order')
        if (cached) {
          try {
            const parsed = typeof cached === 'string' ? JSON.parse(cached) : cached
            if (parsed && (String(parsed.orderId) === String(this.data.orderId) || !this.data.orderId)) {
              order = parsed
            }
          } catch (_e) {
            // ignore JSON parse error
          }
        }
      }

      // 2. 本地缓存未命中时，调用后端历史消费账单接口回退拉取
      if (!order && this.data.orderId) {
        order = await this.fetchOrderFromBackend(this.data.orderId)
      }

      // 3. 装配页面数据模型
      if (order) {
        this.populateOrderData(order)
      } else {
        // 兜底防御装配
        this.setData({
          items: [{
            dishId: 1,
            dishName: '精选菜品',
            price: '0.00',
            quantity: 1,
            rating: 0,
            ratingText: RATING_TEXTS[0],
            userManuallyRated: false,
            ratingAutoCalculated: false,
            positiveTags: [...POSITIVE_TAG_PRESETS],
            negativeTags: [...NEGATIVE_TAG_PRESETS],
            selectedTags: [],
            selectedTagsMap: {},
            comment: ''
          }]
        })
      }

      // 4. 若为只读模式，尝试加载已提交的历史评价数据
      if (this.data.mode === 'viewReview') {
        await this.loadExistingReview(this.data.orderId)
      }
    } catch (err) {
      if (typeof wx.showToast === 'function') {
        wx.showToast({
          title: (err && err.message) || '加载订单信息失败',
          icon: 'none',
          duration: 2000
        })
      }
    } finally {
      this.setData({ loading: false, loaded: true })
    }
  },

  /**
   * 将原始订单数据格式化为评价页面数据结构
   */
  populateOrderData(order) {
    const rawItems = Array.isArray(order.items) ? order.items : []
    const items = rawItems.map((dish) => {
      const name = dish.dishName || dish.name || '精选菜品'
      return {
        dishId: dish.dishId || dish.id || 1,
        dishName: name,
        price: dish.price || '0.00',
        quantity: dish.quantity || 1,
        imageUrl: dish.imageUrl || '',
        rating: 0,
        ratingText: RATING_TEXTS[0],
        userManuallyRated: false,
        ratingAutoCalculated: false,
        positiveTags: [...POSITIVE_TAG_PRESETS],
        negativeTags: [...NEGATIVE_TAG_PRESETS],
        selectedTags: [],
        selectedTagsMap: {},
        comment: ''
      }
    })

    const rawTable = order.tableNumber || this.data.tableNumber || '#A01'
    const tableNumber = String(rawTable).startsWith('#') ? rawTable : `#${rawTable}`

    this.setData({
      orderId: String(order.orderId || this.data.orderId || ''),
      tableNumber,
      partySize: Number(order.partySize) || 1,
      partySizeDesc: order.partySizeDesc || `${order.partySize || 1}人就餐`,
      createTime: order.createTime || '',
      totalAmount: order.totalAmount || '0.00',
      sessionId: order.sessionId || `dining_sess_${order.orderId || Date.now()}`,
      items: items.length > 0 ? items : [{
        dishId: 1,
        dishName: '精选菜品',
        price: '0.00',
        quantity: 1,
        rating: 0,
        ratingText: RATING_TEXTS[0],
        userManuallyRated: false,
        ratingAutoCalculated: false,
        positiveTags: [...POSITIVE_TAG_PRESETS],
        negativeTags: [...NEGATIVE_TAG_PRESETS],
        selectedTags: [],
        selectedTagsMap: {},
        comment: ''
      }]
    })
  },

  /**
   * 后端拉取订单辅助函数
   */
  async fetchOrderFromBackend(orderId) {
    try {
      const openid = this.data.openid || (wx.getStorageSync && wx.getStorageSync('customerOpenid')) || ''
      const storeId = this.data.storeId || '1'
      if (!openid) return null
      const res = await api.get(`/customer/orders/history?openid=${encodeURIComponent(openid)}&storeId=${encodeURIComponent(storeId)}`)
      const list = Array.isArray(res) ? res : []
      return list.find((o) => String(o.orderId || o.id) === String(orderId)) || null
    } catch (_e) {
      return null
    }
  },

  /**
   * 点击总体满意度星级
   */
  /**
   * 点击总体满意度星级
   */
  onSelectOverallRating(e) {
    if (this.data.mode === 'viewReview') return
    const rating = Math.max(1, Math.min(5, Number(e.currentTarget.dataset.rating) || 5))
    this.setData({
      overallRating: rating,
      overallRatingText: RATING_TEXTS[rating] || '',
      userManuallyOverallRated: true
    })
  },

  /**
   * 点击服务满意度星级
   */
  onSelectServiceRating(e) {
    if (this.data.mode === 'viewReview') return
    const rating = Math.max(1, Math.min(5, Number(e.currentTarget.dataset.rating) || 5))
    this.setData({
      serviceRating: rating,
      serviceRatingText: RATING_TEXTS[rating] || '',
      userManuallyServiceRated: true
    })
  },

  /**
   * 一键全五星好评快捷通道
   */
  onOneClickFiveStars() {
    if (this.data.mode === 'viewReview') return
    const items = (this.data.items || []).map((item) => ({
      ...item,
      rating: 5,
      ratingText: RATING_TEXTS[5],
      userManuallyRated: true,
      ratingAutoCalculated: false
    }))
    this.setData({
      overallRating: 5,
      overallRatingText: RATING_TEXTS[5],
      serviceRating: 5,
      serviceRatingText: RATING_TEXTS[5],
      userManuallyOverallRated: true,
      userManuallyServiceRated: true,
      items
    })
    if (typeof wx.showToast === 'function') {
      wx.showToast({
        title: '已填入全五星好评',
        icon: 'success',
        duration: 1500
      })
    }
  },

  /**
   * 点击单个菜品满意度星级
   */
  onSelectDishRating(e) {
    if (this.data.mode === 'viewReview') return
    const dataset = (e && e.currentTarget && e.currentTarget.dataset) || {}
    const dishIdx = Number(dataset.dishIdx)
    const rating = Math.max(1, Math.min(5, Number(dataset.rating) || 5))
    const items = [...this.data.items]
    if (items[dishIdx]) {
      items[dishIdx].rating = rating
      items[dishIdx].ratingText = RATING_TEXTS[rating] || ''
      items[dishIdx].userManuallyRated = true
      items[dishIdx].ratingAutoCalculated = false

      let overallUpdates = {}
      if (!this.data.userManuallyOverallRated) {
        const ratedDishes = items.filter((it) => it.rating > 0)
        if (ratedDishes.length > 0) {
          const sum = ratedDishes.reduce((acc, it) => acc + it.rating, 0)
          const avg = Math.max(1, Math.min(5, Math.round(sum / ratedDishes.length)))
          overallUpdates.overallRating = avg
          overallUpdates.overallRatingText = RATING_TEXTS[avg] || ''
          if (!this.data.userManuallyServiceRated && this.data.serviceRating === 0) {
            overallUpdates.serviceRating = avg
            overallUpdates.serviceRatingText = RATING_TEXTS[avg] || ''
          }
        }
      }

      this.setData({ items, ...overallUpdates })
    }
  },

  /**
   * 切换菜品标签选中状态 (支持多选，并与菜品评分智能实时联动)
   */
  onToggleTag(e) {
    if (this.data.mode === 'viewReview') return
    const dataset = (e && e.currentTarget && e.currentTarget.dataset) || {}
    const dishIdx = Number(dataset.dishIdx)
    const tag = dataset.tag
    if (!tag) return

    const items = [...this.data.items]
    const item = items[dishIdx]
    if (!item) return

    const selectedTags = Array.isArray(item.selectedTags) ? [...item.selectedTags] : []
    const tagIndex = selectedTags.indexOf(tag)
    const selectedTagsMap = { ...(item.selectedTagsMap || {}) }

    if (tagIndex > -1) {
      selectedTags.splice(tagIndex, 1)
      delete selectedTagsMap[tag]
    } else {
      selectedTags.push(tag)
      selectedTagsMap[tag] = true
    }

    item.selectedTags = selectedTags
    item.selectedTagsMap = selectedTagsMap

    // 智能标签与星级评分联动响应
    let negCount = 0
    let posCount = 0
    for (const t of selectedTags) {
      if (this.isNegativeTag(t, item)) {
        negCount++
      } else if (this.isPositiveTag(t, item)) {
        posCount++
      }
    }

    if (negCount > 0) {
      // 存在负向差评标签：评分绝不可为 4~5 星，根据负向标签数量敏锐降星
      let autoRating = 2
      if (negCount >= 2) {
        autoRating = 1 // 2个及以上差评标签 -> 1星 (非常不满意)
      } else if (posCount >= 1) {
        autoRating = 3 // 正负参半折中 -> 3星 (一般)
      } else {
        autoRating = 2 // 仅单个差评标签 -> 2星 (不满意)
      }
      item.rating = autoRating
      item.ratingText = RATING_TEXTS[autoRating]
      item.ratingAutoCalculated = true
    } else if (posCount > 0) {
      // 仅有正向好评标签：自动提升为 5 星
      if (!item.userManuallyRated || item.rating === 0 || item.ratingAutoCalculated || item.rating < 4) {
        item.rating = 5
        item.ratingText = RATING_TEXTS[5]
        item.ratingAutoCalculated = true
      }
    } else {
      // 取消了所有标签
      if (item.ratingAutoCalculated) {
        item.rating = 0
        item.ratingText = '待打分'
        item.ratingAutoCalculated = false
      }
    }

    items[dishIdx] = item

    // 若用户未手动设定总体评分，根据各菜品评分智能联动更新总体评分
    let overallUpdates = {}
    if (!this.data.userManuallyOverallRated) {
      const ratedDishes = items.filter((it) => it.rating > 0)
      if (ratedDishes.length > 0) {
        const sum = ratedDishes.reduce((acc, it) => acc + it.rating, 0)
        const avg = Math.max(1, Math.min(5, Math.round(sum / ratedDishes.length)))
        overallUpdates.overallRating = avg
        overallUpdates.overallRatingText = RATING_TEXTS[avg] || ''
        if (!this.data.userManuallyServiceRated && this.data.serviceRating === 0) {
          overallUpdates.serviceRating = avg
          overallUpdates.serviceRatingText = RATING_TEXTS[avg] || ''
        }
      } else {
        overallUpdates.overallRating = 0
        overallUpdates.overallRatingText = '点击星星或选择标签评分'
      }
    }

    this.setData({ items, ...overallUpdates })
  },

  /**
   * 整体文字建议输入
   */
  onOverallCommentInput(e) {
    if (this.data.mode === 'viewReview') return
    const value = (e && e.detail && e.detail.value) || ''
    this.setData({
      overallComment: value,
      commentLength: value.length
    })
  },

  /**
   * 格式化菜品评价内容字符串
   * 保证同时满足后端 Bean Validation (size 2-500) 并嵌入标签供 Agent-A1/A2 抽取
   */
  formatDishContent(item) {
    const parts = []
    if (item.selectedTags && item.selectedTags.length > 0) {
      parts.push(`【${item.selectedTags.join(', ')}】`)
    }
    if (item.comment && item.comment.trim()) {
      parts.push(item.comment.trim())
    } else if (this.data.overallComment && this.data.overallComment.trim()) {
      parts.push(this.data.overallComment.trim())
    } else {
      parts.push(`${item.dishName}用餐体验满意，口味纯正！`)
    }
    return parts.join(' ').substring(0, 500)
  },

  /**
   * 提交评价主逻辑
   */
  async onSubmitReview() {
    if (this.data.mode === 'viewReview' || this.data.submitting || this.data.hasSubmitted) return

    // 1. 前置合法性校验
    if (!this.data.overallRating || this.data.overallRating < 1) {
      if (typeof wx.showToast === 'function') {
        wx.showToast({ title: '请为总体体验打分', icon: 'none' })
      }
      return
    }
    if (!this.data.serviceRating || this.data.serviceRating < 1) {
      if (typeof wx.showToast === 'function') {
        wx.showToast({ title: '请为服务态度打分', icon: 'none' })
      }
      return
    }

    const items = [...this.data.items]
    let hasUpdatedItems = false

    for (let i = 0; i < items.length; i++) {
      const it = items[i]
      if (!it.rating || it.rating < 1) {
        // 若勾选了标签但未手动点星，从标签智能推导
        if (it.selectedTags && it.selectedTags.length > 0) {
          let negCount = 0
          let posCount = 0
          for (const t of it.selectedTags) {
            if (this.isNegativeTag(t, it)) negCount++
            else if (this.isPositiveTag(t, it)) posCount++
          }
          let inferred = 5
          if (negCount >= 2) inferred = 1
          else if (negCount === 1 && posCount >= 1) inferred = 3
          else if (negCount === 1) inferred = 2
          it.rating = inferred
          it.ratingText = RATING_TEXTS[inferred]
          hasUpdatedItems = true
        } else {
          if (typeof wx.showToast === 'function') {
            wx.showToast({ title: `请为“${it.dishName}”打分`, icon: 'none' })
          }
          return
        }
      }
    }

    if (hasUpdatedItems) {
      this.setData({ items })
    }

    this.setData({ submitting: true })

    try {
      const openid = this.data.openid || (typeof wx.getStorageSync === 'function' ? wx.getStorageSync('customerOpenid') : '') || 'wx_customer_guest'
      const storeId = Number(this.data.storeId) || 1
      const rawTable = String(this.data.tableNumber || '1').replace(/\D/g, '')
      const tableId = Number(rawTable) || 1
      const sessionId = this.data.sessionId || `dining_sess_${this.data.orderId || Date.now()}`

      const parsedOrderId = Number(this.data.orderId)
      const orderIdVal = (!isNaN(parsedOrderId) && parsedOrderId > 0)
        ? parsedOrderId
        : (this.data.orderId ? (Number(String(this.data.orderId).replace(/\D/g, '')) || undefined) : undefined)

      // 组装契约请求负载
      const payload = {
        sessionId,
        storeId,
        tableId,
        tableNumber: this.data.tableNumber,
        openid,
        orderId: orderIdVal,
        overallRating: this.data.overallRating,
        serviceRating: this.data.serviceRating,
        reviews: this.data.items.map((item) => ({
          dishId: Number(item.dishId) || 1,
          rating: Number(item.rating) || 5,
          content: this.formatDishContent(item),
          comment: item.comment || this.data.overallComment || '用餐体验满意！',
          tags: item.selectedTags || []
        }))
      }

      // 2. 调用后端提交接口 POST /api/customer/session/review
      const res = await api.post('/customer/session/review', payload)

      // 3. 本地持久化乐观记录
      if (typeof wx.setStorageSync === 'function') {
        try {
          const detailSnapshot = {
            ...payload,
            overallComment: this.data.overallComment,
            submittedAt: (res && res.submittedAt) || new Date().toISOString(),
            status: (res && res.status) || 'QUEUED'
          }
          wx.setStorageSync(`reviewed_order_${this.data.orderId}`, true)
          wx.setStorageSync(`review_detail_${this.data.orderId}`, JSON.stringify(detailSnapshot))

          // 同步更新 active_review_order 状态
          const cachedActive = wx.getStorageSync('active_review_order')
          if (cachedActive) {
            const activeObj = typeof cachedActive === 'string' ? JSON.parse(cachedActive) : cachedActive
            if (activeObj && String(activeObj.orderId) === String(this.data.orderId)) {
              activeObj.hasReviewed = true
              wx.setStorageSync('active_review_order', JSON.stringify(activeObj))
            }
          }
        } catch (_errStorage) {}
      }

      if (typeof wx.showToast === 'function') {
        wx.showToast({
          title: '评价成功！风味画像自进化中',
          icon: 'success',
          duration: 2000
        })
      }

      this.setData({
        submitting: false,
        hasSubmitted: true
      })

      // 4. 延时平滑返回订单历史列表
      setTimeout(() => {
        this._navigateBackToOrderHistory()
      }, 1500)
    } catch (err) {
      this.setData({ submitting: false })
      if (typeof wx.showToast === 'function') {
        wx.showToast({
          title: (err && err.message) || '评价提交失败，请稍后重试',
          icon: 'none',
          duration: 2500
        })
      }
    }
  },

  /**
   * 加载已提交的历史评价数据 (只读模式)
   */
  async loadExistingReview(orderId) {
    let detail = null

    // 1. 本地缓存直取
    if (typeof wx.getStorageSync === 'function') {
      const cached = wx.getStorageSync(`review_detail_${orderId}`)
      if (cached) {
        try {
          detail = typeof cached === 'string' ? JSON.parse(cached) : cached
        } catch (_e) {}
      }
    }

    // 2. 远程接口查询回退
    if (!detail) {
      try {
        const openid = this.data.openid || (wx.getStorageSync && wx.getStorageSync('customerOpenid')) || ''
        const remoteRes = await api.get(`/customer/session/reviews?orderId=${encodeURIComponent(orderId)}&openid=${encodeURIComponent(openid)}`)
        if (remoteRes && typeof remoteRes === 'object') {
          detail = remoteRes
        }
      } catch (_remoteErr) {
        // ignore
      }
    }

    // 3. 回填展示
    if (detail) {
      const overallRating = Math.max(1, Math.min(5, Number(detail.overallRating || 5)))
      const serviceRating = Math.max(1, Math.min(5, Number(detail.serviceRating || 5)))
      const overallComment = detail.overallComment || (detail.reviews && detail.reviews[0] && (detail.reviews[0].comment || detail.reviews[0].content)) || ''

      const items = [...this.data.items]
      const revList = Array.isArray(detail.reviews) ? detail.reviews : (Array.isArray(detail.dishReviews) ? detail.dishReviews : [])

      revList.forEach((rev) => {
        const match = items.find((i) => Number(i.dishId) === Number(rev.dishId))
        if (match) {
          match.rating = Number(rev.rating) || 5
          match.ratingText = RATING_TEXTS[match.rating] || ''
          match.selectedTags = Array.isArray(rev.tags) ? rev.tags : []
          const map = {}
          match.selectedTags.forEach((t) => { map[t] = true })
          match.selectedTagsMap = map
          match.comment = rev.comment || rev.content || ''
        }
      })

      this.setData({
        overallRating,
        overallRatingText: RATING_TEXTS[overallRating] || '',
        serviceRating,
        serviceRatingText: RATING_TEXTS[serviceRating] || '',
        overallComment,
        commentLength: overallComment.length,
        items
      })
    } else {
      this.setData({
        overallRating: 5,
        overallRatingText: RATING_TEXTS[5],
        serviceRating: 5,
        serviceRatingText: RATING_TEXTS[5]
      })
    }
  },

  /**
   * 安全返回历史账单列表，保障页面栈闭环
   */
  _navigateBackToOrderHistory() {
    const doRedirect = () => {
      if (typeof wx.redirectTo === 'function') {
        wx.redirectTo({
          url: '/pages/order-history/order-history',
          fail() {
            if (typeof wx.reLaunch === 'function') {
              wx.reLaunch({ url: '/pages/order-history/order-history' })
            }
          }
        })
      } else if (typeof wx.reLaunch === 'function') {
        wx.reLaunch({ url: '/pages/order-history/order-history' })
      }
    }

    let handled = false
    if (typeof getCurrentPages === 'function') {
      try {
        const pages = getCurrentPages()
        if (Array.isArray(pages)) {
          if (pages.length <= 1) {
            doRedirect()
            handled = true
          } else {
            const prev = pages[pages.length - 2]
            const prevRoute = (prev && (prev.route || prev.__route__)) || ''
            if (!prevRoute.includes('order-history')) {
              doRedirect()
              handled = true
            }
          }
        }
      } catch (_e) {}
    }
    if (!handled && typeof wx.navigateBack === 'function') {
      wx.navigateBack({
        fail() {
          doRedirect()
        }
      })
    } else if (!handled) {
      doRedirect()
    }
  },

  /**
   * 只读模式返回上一页
   */
  onGoBack() {
    this._navigateBackToOrderHistory()
  }
})
