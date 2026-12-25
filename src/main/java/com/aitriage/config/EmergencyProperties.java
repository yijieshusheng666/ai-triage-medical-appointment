package com.aitriage.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "triage.emergency")
public class EmergencyProperties {

    private String hospitalAddress;
    private String route;
    private List<String> precautions = new ArrayList<>();
    private int callNumber = 120;
}
