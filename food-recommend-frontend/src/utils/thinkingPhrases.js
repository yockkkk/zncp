/**
 * 场景化「思考中」等待文案（纯展示性质，不用于反映后端真实执行过程）。
 * 双层策略：
 * 1. pickThinkingPhrases(question)：按用户提问关键词返回文案池，等待期间轮播展示；
 * 2. phraseForTool(toolName)：真实 thought 帧到达时，按工具名映射更精确的单句文案。
 */

// 兜底通用文案池（全部关键词均未命中时使用）
const FALLBACK_THINKING_PHRASES = [
  '正在理解您的问题…',
  '正在调用知识库…',
  '正在分析问题…',
  '正在组织回答…',
  '正在整理分析结论…',
  '正在核对数据口径…'
]

// 提问关键词到文案池的映射规则（按数组顺序匹配，命中第一条即返回）
const QUESTION_PHRASE_RULES = [
  {
    keywords: ['销量', '排行', '卖得', '热销', 'top'],
    phrases: [
      '正在统计菜品销量…',
      '正在汇总出餐流水…',
      '正在按份数排序…',
      '正在核对销售额…',
      '正在整理排行榜…'
    ]
  },
  {
    keywords: ['菜品', '菜', '配方', '配料', '食材'],
    phrases: ['正在查看菜品信息…', '正在检索菜品档案…', '正在核对配料与成本…', '正在分析菜品结构…']
  },
  {
    keywords: ['顾客', '用户', '画像', '偏好'],
    phrases: ['正在分析顾客画像…', '正在读取消费偏好…', '正在汇总口味标签…', '正在整理人群特征…']
  },
  {
    keywords: ['桌', '台', '清台', '翻台'],
    phrases: ['正在查看桌台状态…', '正在核对就餐会话…', '正在汇总翻台情况…']
  },
  {
    keywords: ['订单', '出餐', '后厨', '催单'],
    phrases: ['正在查询订单进度…', '正在核对后厨队列…', '正在汇总出餐效率…']
  },
  {
    keywords: ['评价', '口碑', '评分', '评论'],
    phrases: ['正在读取顾客评价…', '正在分析口碑趋势…', '正在汇总差评原因…']
  },
  {
    keywords: ['建议', '优化', '改良', '怎么办', '如何'],
    phrases: ['正在分析经营问题…', '正在生成改进建议…', '正在推演解决方案…']
  },
  {
    keywords: ['钱', '收入', '营收', '利润', '毛利', '损耗'],
    phrases: ['正在核算营收数据…', '正在分析毛利结构…', '正在对账损耗金额…']
  }
]

// 工具名到精确文案的映射（真实 thought 帧到达时使用）
const TOOL_PHRASE_MAP = {
  query_sales_aggregation: '正在统计销量数据…',
  compare_ingredients: '正在核对配料数据…',
  query_ingredient_detail: '正在核对配料数据…',
  query_all_ingredients_ranking: '正在核对配料数据…',
  search_dishes: '正在检索菜品…',
  query_dish_reviews: '正在读取顾客评价…',
  query_session_stats: '正在汇总就餐会话…',
  query_revenue_summary: '正在核算营收…',
  query_waiter_performance: '正在统计员工绩效…',
  query_table_panorama: '正在查看桌台状态…',
  query_table_detail: '正在查看桌台状态…',
  query_abnormal_clear_logs: '正在对账异常清台…',
  query_customer_profiles: '正在分析顾客画像…',
  render_chart: '正在绘制图表…',
  navigate: '正在准备页面跳转…',
  transfer_table: '正在执行换桌…',
  rush_order: '正在处理催单…',
  mark_dish_status: '正在更新菜品状态…',
  audit_dish_return: '正在审核退菜…',
  query_tables: '正在查看桌台…',
  query_pending_orders: '正在查询待出餐订单…',
  query_my_performance: '正在统计个人绩效…'
}

/**
 * 按用户提问关键词选择等待文案池。
 * @param {string} question 用户原始提问
 * @returns {string[]} 文案池（命中多条关键词时取第一条命中的规则，未命中则返回兜底池）
 */
export function pickThinkingPhrases(question) {
  const text = typeof question === 'string' ? question.toLowerCase() : ''
  if (text) {
    const hit = QUESTION_PHRASE_RULES.find((rule) =>
      rule.keywords.some((keyword) => text.includes(keyword))
    )
    if (hit) return hit.phrases
  }
  return FALLBACK_THINKING_PHRASES
}

/**
 * 按工具名映射单句等待文案。
 * @param {string} toolName thought 帧中的工具名
 * @returns {string|null} 命中返回文案，未命中返回 null
 */
export function phraseForTool(toolName) {
  if (!toolName || typeof toolName !== 'string') return null
  return TOOL_PHRASE_MAP[toolName] || null
}
