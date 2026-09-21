package com.example.foodrecommend.config;

import com.example.foodrecommend.security.JwtTokenProvider;
import com.example.foodrecommend.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * WebSocket STOMP 帧鉴权拦截器（SEC-3）。
 *
 * <p>CONNECT：必须携带 {@code Authorization: Bearer <jwt>}，且角色为门店员工
 * （WAITER/OWNER/ADMIN），否则拒绝连接——杜绝任何人匿名订阅门店实时订单事件。</p>
 *
 * <p>SUBSCRIBE：订阅 {@code /topic/store/{storeId}/...} 系列目的地前必须已通过
 * CONNECT 鉴权。当前系统为单门店模型（sys_user 无 store_id 字段），门店粒度的
 * 订阅隔离在员工角色统一可见的前提下由角色校验承担；若未来扩展多门店，
 * 需为 sys_user 增加 store_id 并在此比对目标 storeId 与令牌归属门店。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WebSocketAuthChannelInterceptor implements ChannelInterceptor {

    private static final Set<String> STAFF_ROLES = Set.of("WAITER", "OWNER", "ADMIN");
    private static final String STORE_TOPIC_PREFIX = "/topic/store/";

    private final JwtTokenProvider jwtTokenProvider;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }
        StompCommand command = accessor.getCommand();
        if (StompCommand.CONNECT.equals(command)) {
            handleConnect(accessor);
        } else if (StompCommand.SUBSCRIBE.equals(command)) {
            handleSubscribe(accessor);
        }
        return message;
    }

    private void handleConnect(StompHeaderAccessor accessor) {
        String authorization = accessor.getFirstNativeHeader("Authorization");
        String token = (authorization != null && authorization.startsWith("Bearer "))
                ? authorization.substring(7) : null;
        if (token == null || !jwtTokenProvider.validateToken(token)) {
            log.warn("[WebSocket] CONNECT rejected: missing or invalid token, sessionId={}", accessor.getSessionId());
            throw new IllegalArgumentException("WebSocket 连接未通过身份认证");
        }
        String role = jwtTokenProvider.getRole(token);
        if (role == null || !STAFF_ROLES.contains(role)) {
            log.warn("[WebSocket] CONNECT rejected: role={} not allowed, sessionId={}", role, accessor.getSessionId());
            throw new IllegalArgumentException("实时看板仅对门店员工角色开放");
        }
        String username = jwtTokenProvider.getUsername(token);
        accessor.setUser(new UsernamePasswordAuthenticationToken(
                new UserPrincipal(jwtTokenProvider.getUserId(token), username, role),
                null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
        log.info("[WebSocket] CONNECT authenticated: user={}, role={}, sessionId={}",
                username, role, accessor.getSessionId());
    }

    private void handleSubscribe(StompHeaderAccessor accessor) {
        String destination = accessor.getDestination();
        if (destination == null || !destination.startsWith(STORE_TOPIC_PREFIX)) {
            return;
        }
        if (accessor.getUser() == null) {
            log.warn("[WebSocket] SUBSCRIBE rejected: unauthenticated session {} -> {}",
                    accessor.getSessionId(), destination);
            throw new IllegalArgumentException("订阅门店实时事件前必须先完成身份认证");
        }
    }
}
