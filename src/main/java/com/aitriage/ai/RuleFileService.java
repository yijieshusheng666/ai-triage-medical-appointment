package com.aitriage.ai;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * 规则/映射/提示词外置管理：首次启动时把 classpath 默认配置复制到外部目录，
 * 之后从外部目录读取；管理员可直接修改文件，规则提供方按文件修改时间热加载。
 */
@Service
public class RuleFileService {

    private static final List<String> DEFAULT_FILES = List.of(
            "emergency-rules.json",
            "department-mapping.json",
            "report-indicator-mapping.json"
    );

    private static final List<String> DEFAULT_PROMPTS = List.of(
            "triage-extract.md",
            "triage-recommend.md",
            "report-reading.md"
    );

    private final Path rulesDir;

    public RuleFileService(@Value("${aitriage.rules-dir:./rules}") String rulesDir) {
        this.rulesDir = Path.of(rulesDir);
    }

    @PostConstruct
    public void copyDefaults() throws IOException {
        Files.createDirectories(rulesDir);
        for (String name : DEFAULT_FILES) {
            copyIfAbsent("rules/" + name, rulesDir.resolve(name));
        }
        Path promptsDir = rulesDir.resolve("prompts");
        Files.createDirectories(promptsDir);
        for (String name : DEFAULT_PROMPTS) {
            copyIfAbsent("prompts/" + name, promptsDir.resolve(name));
        }
    }

    private void copyIfAbsent(String classpathName, Path target) throws IOException {
        if (Files.notExists(target)) {
            ClassPathResource resource = new ClassPathResource(classpathName);
            try (InputStream in = resource.getInputStream()) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    public String read(String name) {
        try {
            return Files.readString(rulesDir.resolve(name), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("读取规则文件失败: " + name, ex);
        }
    }

    public long lastModified(String name) {
        try {
            return Files.getLastModifiedTime(rulesDir.resolve(name)).toMillis();
        } catch (IOException ex) {
            return -1;
        }
    }

    public String readPrompt(String name) {
        try {
            return Files.readString(rulesDir.resolve("prompts").resolve(name), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("读取提示词失败: " + name, ex);
        }
    }

    public long promptLastModified(String name) {
        try {
            return Files.getLastModifiedTime(rulesDir.resolve("prompts").resolve(name)).toMillis();
        } catch (IOException ex) {
            return -1;
        }
    }

    public Path dir() {
        return rulesDir;
    }
}
