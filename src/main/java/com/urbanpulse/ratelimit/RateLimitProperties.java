package com.urbanpulse.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** {@code urbanpulse.rate-limit.*}: requests per minute per client (user name, or IP when anonymous). */
@ConfigurationProperties(prefix = "urbanpulse.rate-limit")
public class RateLimitProperties {

    private boolean enabled = true;
    /** POST /api/classify: the form calls it while the citizen types, so it is higher. */
    private int classifyPerMinute = 60;
    /** POST /api/complaints and POST /api/public/complaints. */
    private int complaintsPerMinute = 10;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getClassifyPerMinute() {
        return classifyPerMinute;
    }

    public void setClassifyPerMinute(int classifyPerMinute) {
        this.classifyPerMinute = classifyPerMinute;
    }

    public int getComplaintsPerMinute() {
        return complaintsPerMinute;
    }

    public void setComplaintsPerMinute(int complaintsPerMinute) {
        this.complaintsPerMinute = complaintsPerMinute;
    }
}
