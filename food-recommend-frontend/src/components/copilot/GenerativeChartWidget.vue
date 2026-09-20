<template>
  <div class="generative-chart-widget">
    <div class="chart-action-bar">
      <div class="chart-badges">
        <span class="type-pill">{{ chartTypeLabel }}</span>
      </div>
      <div class="chart-buttons">
        <el-button size="small" type="primary" link :icon="Picture" @click="exportImage">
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

    <!-- ECharts 画布容器 -->
    <div ref="chartRef" class="echarts-render-dom" />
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

const chartTypeLabel = computed(() => {
  if (props.widget.type === 'LINE_CHART') return '📈 走势折线图'
  if (props.widget.type === 'PIE_CHART') return '🥧 构成占比图'
  return '📊 统计柱状图'
})

const hasExportData = computed(() => {
  return props.widget.exportData && props.widget.exportData.headers && props.widget.exportData.rows
})

// 构建或规范化 ECharts Option
const resolveEchartsOption = () => {
  if (props.widget.echartsOption) {
    return props.widget.echartsOption
  }

  // 兜底：若仅有 items 数据则自适应为柱状图配置
  const items = props.widget.data?.items || props.widget.data || []
  if (Array.isArray(items) && items.length > 0) {
    const xNames = items.map((it) => it.name || it.dishName || '菜品')
    const yValues = items.map((it) => it.sales || it.salesCount || it.value || 0)

    return {
      tooltip: {
        trigger: 'axis',
        axisPointer: { type: 'shadow' }
      },
      grid: {
        left: '3%',
        right: '4%',
        bottom: '8%',
        containLabel: true
      },
      xAxis: {
        type: 'category',
        data: xNames,
        axisLabel: { interval: 0, rotate: 18, color: '#909399', fontSize: 11 }
      },
      yAxis: {
        type: 'value',
        name: '数量',
        axisLabel: { color: '#909399' }
      },
      series: [
        {
          name: '数值',
          type: 'bar',
          data: yValues,
          itemStyle: {
            color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
              { offset: 0, color: '#409EFF' },
              { offset: 1, color: '#79bbff' }
            ]),
            borderRadius: [4, 4, 0, 0]
          }
        }
      ]
    }
  }

  return {}
}

const initChart = () => {
  if (!chartRef.value) return

  if (chartInstance) {
    chartInstance.dispose()
  }

  chartInstance = echarts.init(chartRef.value)
  const option = resolveEchartsOption()
  chartInstance.setOption(option)

  if (window.ResizeObserver) {
    resizeObserver = new ResizeObserver(() => {
      chartInstance && chartInstance.resize()
    })
    resizeObserver.observe(chartRef.value)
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

const exportCsv = () => {
  if (!hasExportData.value) {
    ElMessage.warning('当前图表未包含结构化数据集')
    return
  }

  try {
    const { headers, rows } = props.widget.exportData
    const headerRow = headers.map((h) => `"${String(h).replace(/"/g, '""')}"`).join(',')
    const bodyRows = rows.map((row) =>
      row.map((cell) => `"${String(cell != null ? cell : '').replace(/"/g, '""')}"`).join(',')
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
  if (resizeObserver && chartRef.value) {
    resizeObserver.unobserve(chartRef.value)
    resizeObserver.disconnect()
  }
  if (chartInstance) {
    chartInstance.dispose()
    chartInstance = null
  }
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
  height: 240px;
  background: #ffffff;
  border-radius: 8px;
  border: 1px solid #ebeef5;
  box-sizing: border-box;
}
</style>
