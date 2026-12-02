package com.nutalig.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "openai")
public class OpenAiProperties {

    private String apiKey;
    private String baseUrl;
    private String projectId;
    private String adminApiKey;
    private UsageSyncProperties usageSync = new UsageSyncProperties();

    @Getter
    @Setter
    public static class UsageSyncProperties {
        private boolean enabled;
        private String cron;
        private int lookbackDays = 3;
    }
}
