package com.qtech.zhimian.job.search;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "zhimian.search")
public record JobSearchProperties(String provider, String apiKey, List<String> allowedDomains) {
    public JobSearchProperties {
        allowedDomains = allowedDomains == null ? List.of() : List.copyOf(allowedDomains);
    }
}
