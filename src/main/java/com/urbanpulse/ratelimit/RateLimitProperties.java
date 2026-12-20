package com.urbanpulse.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** {@code urbanpulse.rate-limit.*}: requests per minute per client (user name, or IP when anonymous). */
@ConfigurationProperties(prefix = "urbanpulse.rate-limit")
public class RateLimitProperties {

    public enum Store { REDIS, MEMORY }

    private boolean enabled = true;
    /** REDIS shares the limits across instances; MEMORY counts per instance (tests, demo). */
    private Store store = Store.REDIS;
    /** POST /api/classify: the form calls it while the citizen types, so it is higher. */
    private int classifyPerMinute = 60;
    /** POST /api/complaints and POST /api/public/complaints. */
    private int complaintsPerMinute = 10;
    /** Feedback and photo uploads. */
    private int writesPerMinute = 20;
    /** POST /api/auth/login, per IP address: slows down password guessing. */
    private int loginPerMinute = 10;

    public Store getStore() {
        return store;
    }

    public void setStore(Store store) {
        this.store = store;
    }

    public int getWritesPerMinute() {
        return writesPerMinute;
    }

    public void setWritesPerMinute(int writesPerMinute) {
        this.writesPerMinute = writesPerMinute;
    }

    public int getLoginPerMinute() {
        return loginPerMinute;
    }

    public void setLoginPerMinute(int loginPerMinute) {
        this.loginPerMinute = loginPerMinute;
    }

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
