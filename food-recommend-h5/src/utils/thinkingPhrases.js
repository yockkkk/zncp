/**
 * 智能体思考文案池（纯展示层）
 *
 * 用途：请求进行中时轮播「正在思考」文案，按用户问题意图与思维链步骤动态切换，
 * 让等待过程更具场景感。文案仅为展示，不承载任何业务判定逻辑。
 *
 * 移植说明：逐字移植自 `food-recommend-miniprogram/utils/thinkingPhrases.js`
 * （纯函数、无 wx 依赖；仅把 CommonJS 导出改为 ESM，逻辑零改动）。
 * H5 侧服务员 Copilot 与顾客 Copilot 共用。
 */

// 兜底通用文案池：无法识别意图时使用
const GENERIC_PHRASES = [
  '正在理解您的问题…',
  '正在调用知识库…',
  '正在分析问题…',
  '正在组织回答…',
  '正在整理结论…'
]

// 按关键词匹配的文案池，顺序即优先级
const PHRASE_RULES = [
  {
    keywords: ['菜', '点菜', '加菜', '购物车', '配料', '食材'],
    phrases: ['正在查看菜品信息…', '正在检索菜品档案…', '正在核对配料…', '正在分析菜品结构…']
  },
  {
    keywords: ['订单', '出餐', '进度', '后厨', '催'],
    phrases: ['正在查询订单进度…', '正在核对后厨队列…', '正在确认出餐情况…']
  },
  {
    keywords: ['服务', '倒水', '纸巾', '呼叫'],
    phrases: ['正在处理您的服务请求…', '正在通知服务员…']
  },
  { keywords: ['结账', '买单', '清台', '离店'], phrases: ['正在核对账单…', '正在整理就餐记录…'] },
  {
    keywords: ['推荐', '吃什么', '建议'],
    phrases: ['正在分析您的口味偏好…', '正在挑选合适的菜品…', '正在生成推荐…']
  },
  { keywords: ['健康', '忌口', '过敏'], phrases: ['正在核对健康备注…', '正在筛选适配菜品…'] }
]

/**
 * 按用户问题关键词返回思考文案池（始终返回非空数组）
 */
function pickThinkingPhrases(question) {
  const text = String(question == null ? '' : question)
  if (text.length > 0) {
    for (let i = 0; i < PHRASE_RULES.length; i += 1) {
      const rule = PHRASE_RULES[i]
      if (rule.keywords.some((k) => text.indexOf(k) > -1)) {
        return rule.phrases.slice()
      }
    }
  }
  return GENERIC_PHRASES.slice()
}

// 思维链步骤 -> 文案：按 title/icon 关键词推断
const TRACE_RULES = [
  { keywords: ['定位菜品', '查看菜品', '检索菜品', '菜品'], phrase: '正在查看菜品信息…' },
  { keywords: ['加入购物车', '更新购物车', '购物车'], phrase: '正在更新购物车…' },
  { keywords: ['提交点单', '提交后厨', '下单', '点单'], phrase: '正在提交后厨工单…' },
  { keywords: ['服务', '呼叫'], phrase: '正在通知服务员…' },
  { keywords: ['后厨', '催'], phrase: '正在核对后厨队列…' },
  { keywords: ['结账', '买单', '清台'], phrase: '正在核对账单…' }
]

/**
 * 从 actionTrace 步骤的 title/icon 推断思考文案，无法识别返回 null
 */
function phraseForTrace(stepTitleOrIcon) {
  const text = String(stepTitleOrIcon == null ? '' : stepTitleOrIcon)
  if (!text) return null
  for (let i = 0; i < TRACE_RULES.length; i += 1) {
    const rule = TRACE_RULES[i]
    if (rule.keywords.some((k) => text.indexOf(k) > -1)) {
      return rule.phrase
    }
  }
  return null
}

export { pickThinkingPhrases, phraseForTrace }
