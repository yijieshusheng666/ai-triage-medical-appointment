package com.aitriage.security;

import com.aitriage.domain.Role;

public record AuthContext(Long userId, Role role) {

    public String auditId() {
        return role.name() + ":" + userId;
    }
}
