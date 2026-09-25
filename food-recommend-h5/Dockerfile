FROM node:20-alpine AS build
WORKDIR /app

COPY package*.json ./
RUN npm ci

# mini-styles/ 与 scripts/ 一并拷入：镜像构建时会重跑一次 WXSS→CSS 转换，
# 以证明产物可复现（转换脚本零依赖，只用 node:fs）
COPY . .
RUN npm run convert

# 容器内由本机 Nginx 同域反代 /api 与 /ws（见 nginx.conf），
# 因此这里把接口基址改为相对路径，彻底规避跨域。
# 用写入 .env.production 的方式覆盖，避免依赖 Vite 对进程环境变量的优先级规则。
RUN printf 'VITE_API_BASE=/api\nVITE_WS_BASE=\n' > .env.production \
  && npm run build

FROM nginx:alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 80
