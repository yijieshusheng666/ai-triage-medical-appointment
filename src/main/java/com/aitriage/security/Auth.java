package com.aitriage.security;

import com.aitriage.common.BizException;
import com.aitriage.domain.Role;

public final class Auth {

    private Auth() {
    }

    public static AuthContext require() {
        AuthContext context = AuthContextHolder.get();
        if (context == null) {
            throw BizException.unauthorized("请先登录");
        }
        return context;
    }

    public static AuthContext require(Role... roles) {
        AuthContext context = require();
        for (Role role : roles) {
            if (context.role() == role) {
                return context;
            }
        }
        throw BizException.forbidden("无权执行该操作");
    }

    public static AuthContext requirePatient() {
        return require(Role.PATIENT);
    }

    public static boolean hasRole(Role... roles) {
        AuthContext context = AuthContextHolder.get();
        if (context == null) {
            return false;
        }
        for (Role role : roles) {
            if (context.role() == role) {
                return true;
            }
        }
        return false;
    }
}
