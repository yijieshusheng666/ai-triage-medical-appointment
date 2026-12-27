package com.aitriage.security;

import com.aitriage.common.ApiResponse;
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

@Component
public class AuthFilter extends OncePerRequestFilter {
    public static final String ACCOUNT = AuthContext.class.getName();

    private final IdentityService identityService;
    private final ObjectMapper objectMapper;

    public AuthFilter(IdentityService identityService, ObjectMapper objectMapper) {
        this.identityService = identityService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("Content-Security-Policy", "default-src 'self'; style-src 'self' 'unsafe-inline'; "
                + "img-src 'self' data:; frame-ancestors 'none'; base-uri 'none'; form-action 'self'");
        try {
            if (!"GET".equals(request.getMethod()) && !"HEAD".equals(request.getMethod())
                    && !"triage".equals(request.getHeader("X-Requested-With"))) {
                reject(response, 403, "请从系统页面提交请求");
                return;
            }
            var session = request.getSession(false);
            if (session != null && session.getAttribute(ACCOUNT) instanceof AuthContext account) {
                String expected = request.getHeader("X-Account");
                if ((expected != null && !expected.equals(account.auditId()))
                        || !identityService.exists(account.role(), account.userId())) {
                    reject(response, 401, "登录身份已变更，请刷新页面");
                    return;
                }
                AuthContextHolder.set(account);
            }
            chain.doFilter(request, response);
        } finally {
            AuthContextHolder.clear();
        }
    }

    private void reject(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(objectMapper.writeValueAsString(ApiResponse.error(status, message)));
    }
}
