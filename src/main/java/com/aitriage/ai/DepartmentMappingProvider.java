package com.aitriage.ai;

import com.aitriage.ai.model.DepartmentMapping;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class DepartmentMappingProvider {

    private static final Logger log = LoggerFactory.getLogger(DepartmentMappingProvider.class);
    private static final String FILE = "department-mapping.json";

    private final RuleFileService fileService;
    private final ObjectMapper objectMapper;

    private volatile DepartmentMapping cached;
    private volatile long cachedMtime = -1;

    public DepartmentMappingProvider(RuleFileService fileService, ObjectMapper objectMapper) {
        this.fileService = fileService;
        this.objectMapper = objectMapper;
    }

    public DepartmentMapping get() {
        long mtime = fileService.lastModified(FILE);
        if (cached == null || mtime != cachedMtime) {
            synchronized (this) {
                if (cached == null || mtime != cachedMtime) {
                    try {
                        cached = objectMapper.readValue(fileService.read(FILE), DepartmentMapping.class);
                        cachedMtime = mtime;
                        log.info("科室映射配置已加载，version={}", cached.version());
                    } catch (Exception ex) {
                        if (cached == null) {
                            throw new IllegalStateException("科室映射配置加载失败", ex);
                        }
                        log.error("科室映射配置更新失败，继续使用旧版本: {}", ex.getMessage());
                        cachedMtime = mtime;
                    }
                }
            }
        }
        return cached;
    }
}
