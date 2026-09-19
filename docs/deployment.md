# 智味AI——生产部署与运维指南

## 1. 基础设施拓扑
- 应用服务器：4 Core / 8GB RAM / Linux (Ubuntu 22.04 LTS 或 CentOS 8)
- 数据库服务器：MySQL 8.0+
- 向量存储：Qdrant 1.7+ (端口 6333)
- 对象存储：阿里云 OSS (Bucket 需配置公网可读以供视觉模型拉取)
- 反向代理：Nginx (配置 HTTPS、Gzip 及 WebSocket Upgrade 反代)

## 2. 数据库初始化与迁移
```bash
# 1. 创建数据库并导入表结构
mysql -h <mysql_host> -u root -p < food-recommend-backend/src/main/resources/db/schema-mysql.sql

# 2. 导入基准数据
mysql -h <mysql_host> -u root -p < food-recommend-backend/src/main/resources/db/data-mysql.sql
```

## 3. 后端打包与部署
```bash
cd food-recommend-backend
mvn clean package -DskipTests

# Systemd 守护进程或 Docker 运行
java -Dfile.encoding=UTF-8 -jar target/food-recommend-0.0.1-SNAPSHOT.jar --spring.profiles.active=prod
```

## 4. 前端 Web 部署
```bash
cd food-recommend-frontend
npm install
npm run build

# 将 dist/ 目录发布到 Nginx 静态文件托管目录
```

## 5. Nginx 反向代理配置示例
```nginx
server {
    listen 80;
    server_name your-domain.com;
    return 301 https://$host$request_uri;
}

server {
    listen 443 ssl http2;
    server_name your-domain.com;

    ssl_certificate /etc/nginx/ssl/cert.pem;
    ssl_certificate_key /etc/nginx/ssl/key.pem;

    # 静态 Web 管理后台
    location / {
        root /var/www/food-recommend-frontend/dist;
        try_files $uri $uri/ /index.html;
    }

    # 后端 REST API
    location /api/ {
        proxy_pass http://127.0.0.1:8080/api/;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
    }

    # WebSocket 实时推送
    location /ws/ {
        proxy_pass http://127.0.0.1:8080/ws/;
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
        proxy_read_timeout 3600s;
    }
}
```

## 6. 线上实际部署形态（2026-09 现状）

| 项 | 实际值 |
|---|---|
| 应用主机 | `hynu.site`（腾讯云轻量，Ubuntu，主机名 `VM-0-9-ubuntu`） |
| 后端托管 | systemd 单元 `food-backend.service`（enabled + active，`Restart=always`） |
| 后端产物 | `/opt/food-recommend/food-recommend.jar`，`WorkingDirectory=/opt/food-recommend` |
| 服务端口 | `0.0.0.0:8080`（仅经 Nginx 对外） |
| 数据库 | 本机 MariaDB `127.0.0.1:3306`，库 `food_recommend` |
| 反向代理 | Nginx 1.24：`/` → `127.0.0.1:8080`；`/ws` → WebSocket 升级；`/admin/` → `/var/www/food-admin/` |
| 预览/体验版域名 | `https://food.hynu.site`（Let's Encrypt 证书，`openssl s_client` 校验 `Verify return code: 0`） |

### 6.1 微信小程序服务器域名（必须手工配置，代码无法覆盖）

微信公众平台 →「开发管理 → 开发设置 → 服务器域名」必须包含：

- **request 合法域名**：`https://food.hynu.site`
- **socket 合法域名**：`wss://food.hynu.site`
- **uploadFile 合法域名**：`https://food.hynu.site`
- **downloadFile 合法域名**：`https://food.hynu.site`

注意：只配置 `hynu.site`（不带 `food` 子域）**不会**放行 `food.hynu.site`；域名不能带端口；不支持 IP。

`project.private.config.json` 里的 `urlCheck: false` **只对微信开发者工具有效**，体验版与正式版在真机上始终强制校验。开发者工具控制台出现
`工具未校验合法域名、web-view（业务域名）、TLS 版本以及 HTTPS 证书检查`
说明的是「当前工具已跳过校验」，是提示而非报错；真机上若出现 `request:fail ... not in domain list`，即为域名未配置。

### 6.2 小程序代码包忽略规则（双链路必须一致）

排除清单有且只有两份来源，修改时必须同步：

1. `food-recommend-miniprogram/project.config.json` → `packOptions.ignore`（微信开发者工具预览/上传链路）
2. `food-recommend-miniprogram/ci-shared.cjs` → `ignores`（`npm run preview` / `npm run upload` 的 miniprogram-ci 链路）

两份清单当前共同排除：`node_modules`、`miniprogram_npm`、`**/*.test.cjs`、`*.key`/`private.*.key`、`upload.cjs`、`preview.cjs`、`ci-shared.cjs`、eslint 配置、`README.md`、`config.local.js`、`project.private.config.json`、`package-lock.json`。

漏配的典型后果是测试脚本被打进代码包（实测相差约 130KB），并让「CI 上传正常、开发者工具预览异常」这类双链路不一致问题反复出现。

### 6.3 小程序发布流程

```bash
cd food-recommend-miniprogram

npm run lint      # 必须 0 error 0 warning（CI 使用 --max-warnings 0）
npm test          # 自动化用例全绿

npm run preview   # 编译校验 + 生成真机预览二维码（输出路径见 stdout）
npm run upload    # 版本号取自 package.json，上传后成为体验版
```

上传密钥按以下优先级解析（密钥不入库）：`MINIPROGRAM_PRIVATE_KEY_PATH` → `private.<appid>.key` → `private.key`。

## 7. 后端热更新标准步骤

```bash
# 1. 备份当前产物（必须）
cd /opt/food-recommend
cp food-recommend.jar food-recommend.jar.bak-$(date +%Y%m%d%H%M%S)

# 2. 替换产物（先上传到 /tmp 再 mv，避免半包被加载）
#    scp 新 jar 到 /tmp/food-recommend.jar 后：
mv /tmp/food-recommend.jar /opt/food-recommend/food-recommend.jar

# 3. 重启（仅限本服务，禁止全局 systemctl/docker 操作）
systemctl restart food-backend

# 4. 验证
systemctl is-active food-backend
curl -sS http://127.0.0.1:8080/actuator/health        # 期望 {"status":"UP"}
journalctl -u food-backend -n 80 --no-pager
```

### 7.1 回滚

```bash
systemctl stop food-backend
cp /opt/food-recommend/food-recommend.jar.bak-<时间戳> /opt/food-recommend/food-recommend.jar
systemctl start food-backend
curl -sS http://127.0.0.1:8080/actuator/health
```

### 7.2 核验线上产物是否与源码一致

```bash
sha256sum /opt/food-recommend/food-recommend.jar
sha256sum /opt/food-recommend/source/target/food-recommend-0.0.1-SNAPSHOT.jar
# 两者一致 ⇒ 线上即为当前源码构建产物，无需重新打包
```

## 8. 线上环境变量清单

`food-backend.service` 通过 `Environment=` 注入。以下键名对应 `application-template.yml` 中的占位符，**缺失时对应能力会静默降级**（服务仍能启动，但功能不可用）：

| 键名 | 影响的占位符 / 能力 | 缺失表现 |
|---|---|---|
| `MYSQL_URL` / `MYSQL_USER` / `MYSQL_PASSWORD` | 数据源 | 启动失败 |
| `WX_APPID` / `WX_SECRET` | 微信登录 | 微信静默登录失败 |
| `DASHSCOPE_API_KEY` | `ai.vision.api-key`、`ai.embedding.api-key`、语音转写（paraformer-v2） | **语音识别直接走兜底话术**，日志：`未配置 DashScope API Key，进入自适应语音转写降级模式` |
| `DEEPSEEK_API_KEY` | `ai.rerank.api-key`、`ai.script.api-key` | 智能排序与 Agent 话术降级为规则兜底 |
| `QDRANT_HOST` / `QDRANT_PORT` | 向量库 | 菜品向量检索不可用 |
| `OSS_ENABLED` 及 `OSS_*` | 图片对象存储 | 图片存本地，视觉模型无法拉取公网 URL |
| `JWT_SECRET` / `PRIVACY_CRYPTO_SECRET` | 鉴权签名、隐私字段加密 | 回退到模板默认值，**生产环境必须覆盖** |
| `UPLOAD_LOCAL_PATH` / `UPLOAD_BASE_URL` | `upload.local-path` / `upload.base-url` | 上传目录与公网访问地址异常 |

排查指令（只列键名，不打印值）：

```bash
systemctl show food-backend -p Environment | tr ' ' '\n' | grep -oE '^[A-Z_]+='
```

修改单元文件后执行 `systemctl daemon-reload && systemctl restart food-backend`。
