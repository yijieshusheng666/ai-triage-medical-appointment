package com.aitriage.config;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@Order(0)
public class DatabaseConstraintsInitializer implements ApplicationRunner {

    private final JdbcTemplate jdbcTemplate;

    public DatabaseConstraintsInitializer(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        jdbcTemplate.execute("CREATE TRIGGER IF NOT EXISTS audit_log_no_update BEFORE UPDATE ON audit_log "
                + "FOR EACH ROW CALL 'com.aitriage.config.AuditLogProtectionTrigger'");
        jdbcTemplate.execute("CREATE TRIGGER IF NOT EXISTS audit_log_no_delete BEFORE DELETE ON audit_log "
                + "FOR EACH ROW CALL 'com.aitriage.config.AuditLogProtectionTrigger'");
    }
}
