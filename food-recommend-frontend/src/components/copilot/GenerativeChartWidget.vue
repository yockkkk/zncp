<template>
  <div class="generative-chart-widget">
    <div class="chart-action-bar">
      <div class="chart-badges">
        <span class="type-pill">{{ chartTypeLabel }}</span>
      </div>
      <div class="chart-buttons">
        <el-button
          v-if="hasChartData"
          size="small"
          type="primary"
          link
          :icon="Picture"
          @click="exportImage"
        >
          导出图片
        </el-button>
        <el-button
          v-if="hasExportData"
          size="small"
          type="success"
          link
          :icon="Download"
          @click="exportCsv"
        >
          导出数据
        </el-button>
      </div>
    </div>

    <!-- ECharts 画布容器（高度按图表类型与数据规模自适应） -->
    <div
      v-if="hasChartData"
      ref="chartRef"
      class="echarts-render-dom"
      :style="{ height: `${chartHeight}px` }"
    />

    <!-- 空态：无数据点时给出提示，不渲染空白图表 -->
    <div v-else class="chart-empty-state">暂无可视化数据</div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onBeforeUnmount, watch, nextTick } from 'vue'
import * as echarts from 'echarts'
import { Picture, Download } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'

const props = defineProps({
  widget: {
    type: Object,
    required: true
  }
})

const chartRef = ref(null)
let chartInstance = null
let resizeObserver = null

// 图表配色（多系列与饼图族共用）
const CHART_PALETTE = ['#409EFF', '#67C23A', '#E6A23C', '#F56C6C', '#909399', '#9B59B6', '#1ABC9C']
const BASE_CHART_HEIGHT = 240
const MAX_CHART_HEIGHT = 480

const chartTypeLabel = computed(() => {
  const labels = {
    BAR_CHART: '📊 统计柱状图',
    LINE_CHART: '📈 走势折线图',
    PIE_CHART: '🥧 构成占比图',
    AREA_CHART: '趋势面积图',
    HBAR_CHART: '横向排行图',
    DONUT_CHART: '占比环形图',
    ROSE_CHART: '分布玫瑰图',
    RADAR_CHART: '多维对比图',
    DUAL_AXIS_CHART: '双轴组合图'
  }
  return labels[props.widget.type] || '统计图表'
})

const hasExportData = computed(() => {
  return props.widget.exportData && props.widget.exportData.headers && props.widget.exportData.rows
})

// 归一化单系列数据点：兼容 {name,value} / {name,sales} / {name,salesCount} 与纯数值数组
const normalizeItems = () => {
  const data = props.widget.data
  const raw = (data && !Array.isArray(data) && data.items) || data || []
  if (!Array.isArray(raw)) return []
  return raw
    .filter((item) => item != null)
    .map((item) => {
      if (typeof item === 'number') return { name: String(item), value: item }
      return {
        name: item.name || item.dishName || item.label || '',
        value: Number(item.value ?? item.sales ?? item.salesCount ?? item.count ?? 0)
      }
    })
}

// 后端下发 option 中的数据点总数（用于自适应高度与空态判定）
const optionPointCount = () => {
  const option = props.widget.echartsOption
  if (!option || !Array.isArray(option.series)) return 0
  return option.series.reduce((total, series) => {
    if (!series || series.data == null) return total
    return total + (Array.isArray(series.data) ? series.data.length : 1)
  }, 0)
}

// 结构化多系列数据（双轴组合图：categories + series）
const multiSeriesData = () => {
  const data = props.widget.data
  if (!data || Array.isArray(data) || !Array.isArray(data.series) || !data.series.length)
    return null
  return data
}

// 结构化雷达数据（radar：indicators + series）
const radarData = () => {
  const data = props.widget.data
  if (!data || Array.isArray(data) || !Array.isArray(data.indicators) || !data.indicators.length)
    return null
  if (!Array.isArray(data.series) || !data.series.length) return null
  return data
}

// 是否多系列（后端 option 或结构化数据中任一命中）
const isMultiSeries = () => {
  const option = props.widget.echartsOption
  if (option && Array.isArray(option.series) && option.series.length > 1) return true
  const structured = multiSeriesData()
  return Boolean(structured && structured.series.length > 1)
}

// 空态判定：优先看后端 option，其次按类型看结构化数据或单系列数据点
const hasChartData = computed(() => {
  if (props.widget.echartsOption) {
    return optionPointCount() > 0
  }
  const type = props.widget.type
  if (type === 'RADAR_CHART') {
    return Boolean(radarData()) || normalizeItems().length > 0
  }
  if (type === 'DUAL_AXIS_CHART') {
    const structured = multiSeriesData()
    const hasStructured = Boolean(
      structured && Array.isArray(structured.categories) && structured.categories.length
    )
    return hasStructured || normalizeItems().length > 0
  }
  return normalizeItems().length > 0
})

// 自适应高度：横向排行按条目数伸缩，雷达/双轴固定较高，单系列多点与多系列加高，上限 480px
const chartHeight = computed(() => {
  const type = props.widget.type
  if (type === 'HBAR_CHART') {
    const count = normalizeItems().length || optionPointCount()
    return Math.min(MAX_CHART_HEIGHT, Math.max(BASE_CHART_HEIGHT, count * 32))
  }
  if (type === 'RADAR_CHART' || type === 'DUAL_AXIS_CHART') return 340
  const pointCount = Math.max(normalizeItems().length, optionPointCount())
  if (isMultiSeries() || pointCount > 12) return 320
  return BASE_CHART_HEIGHT
})

// 类目轴兜底：bar / hbar / line / area 四种基础形态
const buildAxisChartOption = (type) => {
  const items = normalizeItems()
  if (!items.length) return {}

  const names = items.map((item) => item.name)
  const values = items.map((item) => item.value)
  const isHBar = type === 'HBAR_CHART'
  const isLine = type === 'LINE_CHART'
  const isArea = type === 'AREA_CHART'

  const categoryAxis = {
    type: 'category',
    data: names,
    axisLabel: { interval: 0, rotate: isHBar ? 0 : 18, color: '#909399', fontSize: 11 }
  }
  const valueAxis = {
    type: 'value',
    name: '数量',
    axisLabel: { color: '#909399', fontSize: 11 },
    splitLine: { lineStyle: { color: '#f0f2f5' } }
  }

  const series = {
    name: '数值',
    type: isLine || isArea ? 'line' : 'bar',
    smooth: isLine || isArea,
    data: values
  }

  if (series.type === 'bar') {
    series.itemStyle = {
      color: new echarts.graphic.LinearGradient(...(isHBar ? [0, 0, 1, 0] : [0, 0, 0, 1]), [
        { offset: 0, color: '#409EFF' },
        { offset: 1, color: '#79bbff' }
      ]),
      borderRadius: isHBar ? [0, 4, 4, 0] : [4, 4, 0, 0]
    }
    series.barMaxWidth = isHBar ? 18 : 34
  } else {
    series.lineStyle = { width: 2.5, color: '#409EFF' }
    series.itemStyle = { color: '#409EFF' }
    series.symbolSize = 6
    if (isArea) {
      series.areaStyle = {
        color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
          { offset: 0, color: 'rgba(64,158,255,0.45)' },
          { offset: 1, color: 'rgba(64,158,255,0.02)' }
        ])
      }
    }
  }

  return {
    tooltip: { trigger: 'axis', axisPointer: { type: isHBar ? 'shadow' : 'line' } },
    grid: { left: '3%', right: '4%', bottom: '8%', containLabel: true },
    xAxis: isHBar ? valueAxis : categoryAxis,
    yAxis: isHBar ? { ...categoryAxis, inverse: true } : valueAxis,
    series: [series]
  }
}

// 饼图族兜底：饼图 / 环形图 / 玫瑰图
const buildPieFamilyOption = (type) => {
  const items = normalizeItems()
  if (!items.length) return {}

  const isDonut = type === 'DONUT_CHART'
  const isRose = type === 'ROSE_CHART'
  const radius = isDonut ? ['42%', '68%'] : isRose ? ['18%', '70%'] : '62%'

  const series = {
    name: props.widget.title || '占比',
    type: 'pie',
    radius,
    center: ['50%', '46%'],
    avoidLabelOverlap: true,
    itemStyle: { borderColor: '#ffffff', borderWidth: 2, borderRadius: 4 },
    label: { fontSize: 11, color: '#606266', formatter: '{b} {d}%' },
    data: items.map((item) => ({ name: item.name, value: item.value }))
  }
  if (isRose) series.roseType = 'radius'

  return {
    color: CHART_PALETTE,
    tooltip: { trigger: 'item', formatter: '{b}: {c} ({d}%)' },
    legend: { bottom: 0, type: 'scroll', textStyle: { fontSize: 11, color: '#606266' } },
    series: [series]
  }
}

// 多系列取值：兼容 series.data 与雷达图常用的 series.values
const seriesValues = (series) => {
  if (!series) return []
  if (Array.isArray(series.data)) return series.data
  if (Array.isArray(series.values)) return series.values
  return []
}

// 雷达图兜底：需 indicators + series，缺失时告警并退化为柱状图
const buildRadarOption = () => {
  const structured = radarData()
  if (!structured) {
    console.warn(
      '[GenerativeChartWidget] 雷达图缺少 indicators/series 数据，已退化为柱状图:',
      props.widget.title
    )
    return buildAxisChartOption('BAR_CHART')
  }

  const allValues = structured.series.flatMap((series) => {
    const values = seriesValues(series)
    return values.map(Number).filter((n) => Number.isFinite(n))
  })
  const fallbackMax = allValues.length ? Math.max(...allValues) : 1

  return {
    color: CHART_PALETTE,
    tooltip: { trigger: 'item' },
    legend: { bottom: 0, textStyle: { fontSize: 11, color: '#606266' } },
    radar: {
      indicator: structured.indicators.map((indicator) => ({
        name: indicator.name,
        max: Number(indicator.max) > 0 ? Number(indicator.max) : fallbackMax
      })),
      radius: '62%',
      axisName: { fontSize: 11, color: '#606266' }
    },
    series: [
      {
        type: 'radar',
        areaStyle: { opacity: 0.15 },
        data: structured.series.map((series) => ({
          name: series.name,
          value: seriesValues(series).map(Number)
        }))
      }
    ]
  }
}

// 双轴组合兜底：需 categories + series，缺失时告警并退化为柱状图
const buildDualAxisOption = () => {
  const structured = multiSeriesData()
  const categories = structured && Array.isArray(structured.categories) ? structured.categories : []
  if (!structured || !categories.length) {
    console.warn(
      '[GenerativeChartWidget] 双轴组合图缺少 categories/series 数据，已退化为柱状图:',
      props.widget.title
    )
    return buildAxisChartOption('BAR_CHART')
  }

  const yAxis = structured.series.map((series, index) => ({
    type: 'value',
    name: series.name,
    position: index === 0 ? 'left' : 'right',
    axisLabel: { color: '#909399', fontSize: 11 },
    splitLine: { show: index === 0, lineStyle: { color: '#f0f2f5' } }
  }))

  return {
    color: CHART_PALETTE,
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    legend: { bottom: 0, textStyle: { fontSize: 11, color: '#606266' } },
    grid: { left: '3%', right: '6%', top: '12%', bottom: '14%', containLabel: true },
    xAxis: {
      type: 'category',
      data: categories,
      axisLabel: { interval: 0, rotate: 18, color: '#909399', fontSize: 11 }
    },
    yAxis,
    series: structured.series.map((series, index) => {
      const isLine = series.type === 'line'
      return {
        name: series.name,
        type: isLine ? 'line' : 'bar',
        yAxisIndex: Math.min(index, yAxis.length - 1),
        smooth: isLine,
        symbolSize: 6,
        barMaxWidth: 22,
        itemStyle: { borderRadius: isLine ? 0 : [4, 4, 0, 0] },
        data: seriesValues(series).map(Number)
      }
    })
  }
}

// 构建或规范化 ECharts Option：优先使用后端下发的完整 option，缺失时按 type 分别兜底
const resolveEchartsOption = () => {
  if (props.widget.echartsOption) {
    return props.widget.echartsOption
  }

  const type = props.widget.type
  if (type === 'PIE_CHART' || type === 'DONUT_CHART' || type === 'ROSE_CHART') {
    return buildPieFamilyOption(type)
  }
  if (type === 'RADAR_CHART') {
    return buildRadarOption()
  }
  if (type === 'DUAL_AXIS_CHART') {
    return buildDualAxisOption()
  }
  return buildAxisChartOption(type)
}

const initChart = () => {
  if (!chartRef.value) return

  const option = resolveEchartsOption()
  if (!option || !Object.keys(option).length) return

  if (chartInstance) {
    chartInstance.dispose()
  }

  chartInstance = echarts.init(chartRef.value)
  chartInstance.setOption(option)

  if (window.ResizeObserver) {
    resizeObserver = new ResizeObserver(() => {
      chartInstance && chartInstance.resize()
    })
    resizeObserver.observe(chartRef.value)
  }
}

const disposeChart = () => {
  if (resizeObserver && chartRef.value) {
    resizeObserver.unobserve(chartRef.value)
    resizeObserver.disconnect()
    resizeObserver = null
  }
  if (chartInstance) {
    chartInstance.dispose()
    chartInstance = null
  }
}

const exportImage = () => {
  if (!chartInstance) {
    ElMessage.warning('图表正在渲染中，请稍候')
    return
  }

  try {
    const dataUrl = chartInstance.getDataURL({
      type: 'png',
      pixelRatio: 2,
      backgroundColor: '#ffffff'
    })

    const filename = `${props.widget.title || '经营分析图表'}_${Date.now()}.png`
    const link = document.createElement('a')
    link.href = dataUrl
    link.download = filename
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)

    ElMessage.success('图表图片导出成功！')
  } catch (err) {
    ElMessage.error('导出图表图片失败: ' + err.message)
  }
}

// CSV 导出：表头与行均按实际列数逐列序列化，天然支持多系列（categories + 各 series 列）
const exportCsv = () => {
  if (!hasExportData.value) {
    ElMessage.warning('当前图表未包含结构化数据集')
    return
  }

  try {
    const { headers, rows } = props.widget.exportData
    const headerRow = headers.map((h) => `"${String(h).replace(/"/g, '""')}"`).join(',')
    const bodyRows = rows.map((row) =>
      (Array.isArray(row) ? row : [row])
        .map((cell) => `"${String(cell != null ? cell : '').replace(/"/g, '""')}"`)
        .join(',')
    )

    const csvContent = '\uFEFF' + [headerRow, ...bodyRows].join('\r\n')
    const blob = new Blob([csvContent], { type: 'text/csv;charset=utf-8;' })
    const url = URL.createObjectURL(blob)

    const filename = `${props.widget.title || '经营数据报表'}_${Date.now()}.csv`
    const link = document.createElement('a')
    link.href = url
    link.download = filename
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
    URL.revokeObjectURL(url)

    ElMessage.success('报表数据 CSV 导出成功！')
  } catch (err) {
    ElMessage.error('导出 CSV 失败: ' + err.message)
  }
}

onMounted(() => {
  nextTick(() => {
    initChart()
  })
})

watch(
  () => props.widget,
  () => {
    nextTick(() => {
      // 无数据或容器未挂载时销毁实例（空态由模板提示）
      if (!hasChartData.value || !chartRef.value) {
        disposeChart()
        return
      }
      if (chartInstance) {
        chartInstance.setOption(resolveEchartsOption(), true)
        chartInstance.resize()
      } else {
        initChart()
      }
    })
  },
  { deep: true }
)

onBeforeUnmount(() => {
  disposeChart()
})
</script>

<style scoped>
.generative-chart-widget {
  width: 100%;
  margin-top: 8px;
}

.chart-action-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 6px;
  padding: 0 4px;
}

.type-pill {
  font-size: 11px;
  padding: 2px 8px;
  background: rgba(64, 158, 255, 0.1);
  color: #409eff;
  border-radius: 10px;
  font-weight: 500;
}

.chart-buttons {
  display: flex;
  gap: 8px;
}

.echarts-render-dom {
  width: 100%;
  background: #ffffff;
  border-radius: 8px;
  border: 1px solid #ebeef5;
  box-sizing: border-box;
}

/* 空态提示：简洁居中灰字，不渲染空白画布 */
.chart-empty-state {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 160px;
  background: #ffffff;
  border: 1px dashed #ebeef5;
  border-radius: 8px;
  color: #909399;
  font-size: 12px;
  box-sizing: border-box;
}
</style>
