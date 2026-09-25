import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'

// https://vite.dev/config/
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')

  // 开发期 WebSocket 反代目标。默认指向生产后端，从而无需在本机启动 Spring Boot；
  // 改为本机后端时设 VITE_WS_PROXY_TARGET=http://localhost:8080。
  const wsTarget = env.VITE_WS_PROXY_TARGET || 'https://food.hynu.site'

  return {
    // 与 nginx 的托管路径保持一致：独立端口/域名部署用 '/'；若与管理端共域需改为 '/h5/'
    base: '/',
    plugins: [vue()],
    server: {
      port: 5174,
      proxy: {
        // 开发期与线上 nginx 反代行为保持一致，避免"本地能跑线上挂"
        '/api': {
          target: env.VITE_API_PROXY_TARGET || 'https://food.hynu.site',
          changeOrigin: true
        },
        '/ws': {
          target: wsTarget,
          ws: true,
          changeOrigin: true,
          secure: true,
          configure(proxy) {
            // 关键：后端 STOMP 端点有握手 Origin 白名单（app.websocket.allowed-origins），
            // 生产用的是默认值 localhost:5173，小程序能连是因为它不发 Origin，
            // 而浏览器一定会发 —— 因此这里在反代时剥离 Origin，避免 403。
            // 安全性：STOMP CONNECT 仍强制校验 Bearer 令牌与员工角色
            // （WebSocketAuthChannelInterceptor.handleConnect），不会出现匿名订阅。
            proxy.on('proxyReqWs', (proxyReq) => {
              proxyReq.removeHeader('origin')
            })
          }
        }
      }
    },
    build: {
      chunkSizeWarningLimit: 1200,
      rollupOptions: {
        output: {
          manualChunks(id) {
            // 本项目运行时依赖只有 vue / vue-router / pinia / axios，统一拆一个 vendor 包
            if (id.includes('node_modules')) {
              return 'vue-vendor'
            }
          }
        }
      }
    }
  }
})
