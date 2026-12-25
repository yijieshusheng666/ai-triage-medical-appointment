package com.aitriage.config;

import org.h2.api.Trigger;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * 审计日志数据库级防篡改：阻止 UPDATE 与 DELETE。
 */
public class AuditLogProtectionTrigger implements Trigger {

    @Override
    public void init(Connection conn, String schemaName, String triggerName,
                     String tableName, boolean before, int type) {
    }

    @Override
    public void fire(Connection conn, Object[] oldRow, Object[] newRow) throws SQLException {
        throw new SQLException("审计日志不可修改或删除", "45000");
    }

    @Override
    public void close() {
    }

    @Override
    public void remove() {
    }
}
