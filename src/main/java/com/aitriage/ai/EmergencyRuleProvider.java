package com.aitriage.ai;

import com.aitriage.ai.model.EmergencyRuleSet;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class EmergencyRuleProvider {

    private static final Logger log = LoggerFactory.getLogger(EmergencyRuleProvider.class);
    private static final String FILE = "emergency-rules.json";

    private final RuleFileService fileService;
    private final ObjectMapper objectMapper;

    private volatile EmergencyRuleSet cached;
    private volatile long cachedMtime = -1;

    public EmergencyRuleProvider(RuleFileService fileService, ObjectMapper objectMapper) {
        this.fileService = fileService;
        this.objectMapper = objectMapper;
    }

    public EmergencyRuleSet get() {
        long mtime = fileService.lastModified(FILE);
        if (cached == null || mtime != cachedMtime) {
            synchronized (this) {
                if (cached == null || mtime != cachedMtime) {
                    try {
                        cached = objectMapper.readValue(fileService.read(FILE), EmergencyRuleSet.class);
                        cachedMtime = mtime;
                        log.info("急诊规则库已加载，version={}，规则数={}", cached.version(), cached.rules().size());
                    } catch (Exception ex) {
                        if (cached == null) {
                            throw new IllegalStateException("急诊规则库加载失败", ex);
                        }
                        log.error("急诊规则库更新失败，继续使用旧版本: {}", ex.getMessage());
                        cachedMtime = mtime;
                    }
                }
            }
        }
        return cached;
    }
}
