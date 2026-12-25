package com.aitriage.security;

import com.aitriage.common.ApiResponse;
import com.aitriage.domain.Role;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 演示环境身份鉴权：通过 X-User-Id + X-Role 头识别角色。
 * 文档未定义登录/注册接口，故不在本版新增登录接口；生产环境应对接院内统一认证。
 */
@Component
public class AuthFilter extends OncePerRequestFilter {

    public static final String HEADER_USER_ID = "X-User-Id";
    public static final String HEADER_ROLE = "X-Role";

    private final IdentityService identityService;
    private final ObjectMapper objectMapper;

    public AuthFilter(IdentityService identityService, ObjectMapper objectMapper) {
        this.identityService = identityService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            String userIdHeader = request.getHeader(HEADER_USER_ID);
            String roleHeader = request.getHeader(HEADER_ROLE);
            if (userIdHeader == null || userIdHeader.isBlank()) {
                if (roleHeader != null && !roleHeader.isBlank()) {
                    unauthorized(response, "缺少 X-User-Id");
                    return;
                }
                chain.doFilter(request, response);
                return;
            }
            if (roleHeader == null || roleHeader.isBlank()) {
                unauthorized(response, "缺少 X-Role");
                return;
            }
            long userId;
            try {
                userId = Long.parseLong(userIdHeader.trim());
            } catch (NumberFormatException ex) {
                unauthorized(response, "X-User-Id 格式不正确");
                return;
            }
            Role role;
            try {
                role = Role.valueOf(roleHeader.trim().toUpperCase());
            } catch (IllegalArgumentException ex) {
                unauthorized(response, "X-Role 不合法");
                return;
            }
            if (!identityService.exists(role, userId)) {
                unauthorized(response, "账号不存在或角色不匹配");
                return;
            }
            AuthContextHolder.set(new AuthContext(userId, role));
            chain.doFilter(request, response);
        } finally {
            AuthContextHolder.clear();
        }
    }

    private void unauthorized(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(objectMapper.writeValueAsString(ApiResponse.error(401, message)));
    }
}
