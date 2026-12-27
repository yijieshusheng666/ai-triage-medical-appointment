package com.aitriage.web;

import com.aitriage.common.ApiResponse;
import com.aitriage.common.BizException;
import com.aitriage.domain.Role;
import com.aitriage.security.*;
import com.aitriage.service.AuditService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/session")
public class SessionController {
    private final DemoAccounts accounts;
    private final IdentityService identities;
    private final AuditService audit;

    public SessionController(DemoAccounts accounts, IdentityService identities, AuditService audit) {
        this.accounts = accounts;
        this.identities = identities;
        this.audit = audit;
    }

    @PostMapping
    public ApiResponse<AuthContext> login(@RequestBody Login login, HttpServletRequest request) {
        AuthContext account = new AuthContext(login.userId(), login.role());
        if (!accounts.matches(account, login.code()) || !identities.exists(account.role(), account.userId())) {
            throw BizException.unauthorized("账号或访问码不正确");
        }
        if (request.getSession(false) != null) {
            request.getSession().invalidate();
        }
        request.getSession(true).setAttribute(AuthFilter.ACCOUNT, account);
        audit.log(account.auditId(), "LOGIN", "ACCOUNT", account.userId());
        return ApiResponse.ok(account);
    }

    @GetMapping
    public ApiResponse<AuthContext> current() {
        return ApiResponse.ok(Auth.require());
    }

    @DeleteMapping
    public ApiResponse<Void> logout(HttpServletRequest request) {
        AuthContext account = Auth.require();
        request.getSession().invalidate();
        audit.log(account.auditId(), "LOGOUT", "ACCOUNT", account.userId());
        return ApiResponse.ok();
    }

    public record Login(Role role, Long userId, String code) {}
}
