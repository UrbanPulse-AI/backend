package com.urbanpulse.llm;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** {@code urbanpulse.llm.*}. The feature is off unless an API key is set. */
@ConfigurationProperties(prefix = "urbanpulse.llm")
public class LlmProperties {

    private final Gemini gemini = new Gemini();
    /** Whole budget for one classification, retry included. */
    private Duration timeout = Duration.ofSeconds(3);
    private Duration connectTimeout = Duration.ofSeconds(1);
    private int breakerFailureThreshold = 5;
    private Duration breakerOpenFor = Duration.ofSeconds(30);

    public Gemini getGemini() {
        return gemini;
    }

    public Duration getTimeout() {
        return timeout;
    }

    public void setTimeout(Duration timeout) {
        this.timeout = timeout;
    }

    public Duration getConnectTimeout() {
        return connectTimeout;
    }

    public void setConnectTimeout(Duration connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public int getBreakerFailureThreshold() {
        return breakerFailureThreshold;
    }

    public void setBreakerFailureThreshold(int breakerFailureThreshold) {
        this.breakerFailureThreshold = breakerFailureThreshold;
    }

    public Duration getBreakerOpenFor() {
        return breakerOpenFor;
    }

    public void setBreakerOpenFor(Duration breakerOpenFor) {
        this.breakerOpenFor = breakerOpenFor;
    }

    public static class Gemini {
        /** From GEMINI_API_KEY. Empty = LLM off. */
        private String apiKey = "";
        /** From GEMINI_MODEL. */
        private String model = "gemini-3.5-flash-lite";
        private String baseUrl = "https://generativelanguage.googleapis.com";

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }
    }
}
