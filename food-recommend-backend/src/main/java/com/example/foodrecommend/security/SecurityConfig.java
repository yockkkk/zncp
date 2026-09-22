package com.example.foodrecommend.security;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                // 异步派发放行（SseEmitter 完成阶段）：此时原请求线程已结束、SecurityContext 已清空，
                // 若不放行会在 SSE 流收尾时抛 AccessDenied，而响应已提交无法处理，导致连接被重置、chunked 终止符丢失。
                // 真正的鉴权仍发生在 REQUEST 派发（URL 规则 + 控制器方法级 @PreAuthorize），安全语义不变。
                .dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()
                // Swagger UI
                .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                // Actuator health check
                .requestMatchers("/actuator/health").permitAll()
                // 公开接口
                .requestMatchers("/api/auth/**").permitAll()
                // 顾客登录入口公开（签发绑定 openid 的 JWT）
                .requestMatchers("/api/customer/auth/**").permitAll()
                // 顾客语音与结构化标签录入放行（双层防御：避免小程序在未登录或网络波动时 401 误杀；空台误开快速释放）
                .requestMatchers("/api/customer/session/voice", "/api/customer/session/voice-text", "/api/customer/voice", "/api/customer/voice-text", "/api/customer/session/tags/update", "/api/customer/session/cancel-empty", "/api/customer/session/release-empty").permitAll()
                // 其余顾客接口必须持顾客/员工令牌访问，openid 以令牌为准（SEC-1）
                .requestMatchers("/api/customer/**").authenticated()
                // WebSocket 握手放行，STOMP CONNECT/SUBSCRIBE 帧由 ChannelInterceptor 鉴权（SEC-3）
                .requestMatchers("/ws/**", "/ws").permitAll()
                // 静态资源
                .requestMatchers("/uploads/**").permitAll()
                // 服务员接口（管理员/老板拥有全局调度与查看后厨权限）
                .requestMatchers("/api/waiter/**").hasAnyRole("WAITER", "OWNER", "ADMIN")
                // 桌位接口（老板、管理员和服务员均可查看与清台，细粒度由方法级注解控制）
                .requestMatchers("/api/owner/tables", "/api/owner/tables/**").hasAnyRole("OWNER", "ADMIN", "WAITER")
                // 老板接口
                .requestMatchers("/api/owner/**").hasAnyRole("OWNER", "ADMIN")
                // 文件上传（认证即可）
                .requestMatchers("/api/upload/**").authenticated()
                // 旧 API 路径兼容
                .requestMatchers("/api/admin/**").hasAnyRole("OWNER", "ADMIN")
                .requestMatchers("/api/recommend/**").hasAnyRole("WAITER", "OWNER", "ADMIN")
                // 其他请求需要认证
                .anyRequest().authenticated()
            )
            // 未认证 → 401（前端据此清理登录态并跳转登录页）；
            // 已认证但角色不足 → 403（前端提示权限不足）。
            // 若不显式配置，无状态模式下 Spring 会对未登录请求默认返回 403，
            // 导致「没登录」被前端误显示为「权限不足」。
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint((request, response, authException) -> {
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write(
                            "{\"code\":401,\"message\":\"未登录或登录已过期\",\"data\":null}");
                })
                .accessDeniedHandler((request, response, accessDeniedException) -> {
                    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write(
                            "{\"code\":403,\"message\":\"权限不足，无法访问该资源\",\"data\":null}");
                })
            )
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }
}
