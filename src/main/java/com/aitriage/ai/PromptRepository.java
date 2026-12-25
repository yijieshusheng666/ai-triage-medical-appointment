package com.aitriage.ai;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class PromptRepository {

    private static final Pattern VERSION = Pattern.compile("version:\\s*([0-9.]+)");

    private final RuleFileService fileService;
    private final Map<String, String> versions = new ConcurrentHashMap<>();

    public PromptRepository(RuleFileService fileService) {
        this.fileService = fileService;
    }

    public String load(String name) {
        return fileService.readPrompt(name);
    }

    public String version(String name) {
        return versions.computeIfAbsent(name, key -> {
            Matcher matcher = VERSION.matcher(load(key));
            return matcher.find() ? matcher.group(1) : "unknown";
        });
    }
}
