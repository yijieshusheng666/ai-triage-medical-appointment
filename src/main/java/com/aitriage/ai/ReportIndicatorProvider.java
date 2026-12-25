package com.aitriage.ai;

import com.aitriage.ai.model.ReportIndicatorMapping;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class ReportIndicatorProvider {

    private static final Logger log = LoggerFactory.getLogger(ReportIndicatorProvider.class);
    private static final String FILE = "report-indicator-mapping.json";

    private final RuleFileService fileService;
    private final ObjectMapper objectMapper;

    private volatile ReportIndicatorMapping cached;
    private volatile long cachedMtime = -1;

    public ReportIndicatorProvider(RuleFileService fileService, ObjectMapper objectMapper) {
        this.fileService = fileService;
        this.objectMapper = objectMapper;
    }

    public ReportIndicatorMapping get() {
        long mtime = fileService.lastModified(FILE);
        if (cached == null || mtime != cachedMtime) {
            synchronized (this) {
                if (cached == null || mtime != cachedMtime) {
                    try {
                        cached = objectMapper.readValue(fileService.read(FILE), ReportIndicatorMapping.class);
                        cachedMtime = mtime;
                        log.info("报告指标映射已加载，version={}，指标数={}", cached.version(), cached.indicators().size());
                    } catch (Exception ex) {
                        if (cached == null) {
                            throw new IllegalStateException("报告指标映射加载失败", ex);
                        }
                        log.error("报告指标映射更新失败，继续使用旧版本: {}", ex.getMessage());
                        cachedMtime = mtime;
                    }
                }
            }
        }
        return cached;
    }
}
