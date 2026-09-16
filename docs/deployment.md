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
