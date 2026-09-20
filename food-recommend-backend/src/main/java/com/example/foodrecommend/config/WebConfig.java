package com.example.foodrecommend.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Value("${upload.local-path:./uploads}")
    private String uploadPath;

    /**
     * 跨域配置。
     *
     * 线上经 Nginx 反向代理访问（proxy_pass http://127.0.0.1:8080）。若未开启
     * server.forward-headers-strategy，Spring 不会识别 X-Forwarded-Proto/Host，
     * 会把浏览器携带 Origin 的同源请求误判为跨域，进而在白名单中找不到生产域名，
     * 直接返回 403 Invalid CORS request（表现为登录页报「权限不足」，实际是 CORS 拒绝）。
     *
     * 因此：白名单显式包含生产域名（配合 application.yml 的 forward-headers-strategy），
     * 同时保留本地开发用的 localhost。
     */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOriginPatterns(
                        "http://localhost:*",
                        "https://localhost:*",
                        "https://food.hynu.site",
                        "https://*.hynu.site")
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .allowCredentials(true);
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String absoluteLocation = new java.io.File(uploadPath).getAbsoluteFile().toURI().toString();
        registry.addResourceHandler("/uploads/**")
                .addResourceLocations(absoluteLocation);
    }
}
