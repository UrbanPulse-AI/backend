package com.urbanpulse.events;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** {@code urbanpulse.events.kafka.*}: complaint events to Kafka. Off by default. */
@ConfigurationProperties(prefix = "urbanpulse.events.kafka")
public class EventStreamingProperties {

    private boolean enabled = false;
    private String topic = "urbanpulse.complaint-events";
    private int partitions = 3;
    /** How often the relay looks for unsent events. ISO-8601 (PT1S) or milliseconds: @Scheduled reads it too. */
    private Duration relayInterval = Duration.ofSeconds(1);
    /** How long a relay owns a claimed row; after a crash, another relay retries it after this. */
    private Duration claimFor = Duration.ofSeconds(30);
    /** How long to wait for Kafka to acknowledge one event. */
    private Duration sendTimeout = Duration.ofSeconds(10);
    private int batchSize = 100;
    /** Sent events are deleted from the outbox table after this. */
    private Duration keepPublishedFor = Duration.ofDays(7);

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getTopic() {
        return topic;
    }

    public void setTopic(String topic) {
        this.topic = topic;
    }

    public int getPartitions() {
        return partitions;
    }

    public void setPartitions(int partitions) {
        this.partitions = partitions;
    }

    public Duration getRelayInterval() {
        return relayInterval;
    }

    public void setRelayInterval(Duration relayInterval) {
        this.relayInterval = relayInterval;
    }

    public Duration getClaimFor() {
        return claimFor;
    }

    public void setClaimFor(Duration claimFor) {
        this.claimFor = claimFor;
    }

    public Duration getSendTimeout() {
        return sendTimeout;
    }

    public void setSendTimeout(Duration sendTimeout) {
        this.sendTimeout = sendTimeout;
    }

    public int getBatchSize() {
        return batchSize;
    }

    public void setBatchSize(int batchSize) {
        this.batchSize = batchSize;
    }

    public Duration getKeepPublishedFor() {
        return keepPublishedFor;
    }

    public void setKeepPublishedFor(Duration keepPublishedFor) {
        this.keepPublishedFor = keepPublishedFor;
    }
}
