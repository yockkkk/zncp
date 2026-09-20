package com.example.foodrecommend.security;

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
                // Swagger UI
                .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                // Actuator health check
                .requestMatchers("/actuator/health").permitAll()
                // 公开接口
                .requestMatchers("/api/auth/**").permitAll()
                .requestMatchers("/api/customer/**", "/api/customer/copilot/service/cancel").permitAll()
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
