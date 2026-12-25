package com.aitriage.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * 模型调用记录：仅记录输入摘要（哈希+长度）、输出长度、耗时与是否降级，
 * 不保存患者完整原文，兼顾可追溯与隐私保护。
 */
@Component
public class ModelInvocationLogger {

    private static final Logger log = LoggerFactory.getLogger(ModelInvocationLogger.class);

    public void record(String stage, String input, String output, long durationMs,
                       boolean degraded, String promptVersion) {
        log.info("MODEL_CALL stage={} promptVersion={} inputHash={} inputLength={} outputLength={} durationMs={} degraded={}",
                stage,
                promptVersion,
                hash(input),
                input == null ? 0 : input.length(),
                output == null ? 0 : output.length(),
                durationMs,
                degraded);
    }

    private String hash(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((text == null ? "" : text).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes, 0, 8);
        } catch (Exception ex) {
            return "hash-error";
        }
    }
}
