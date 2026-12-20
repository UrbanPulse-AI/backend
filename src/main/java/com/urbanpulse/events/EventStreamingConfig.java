package com.urbanpulse.events;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableConfigurationProperties(EventStreamingProperties.class)
public class EventStreamingConfig {

    /** The relay and the topic exist only when streaming is on; with it off, nothing talks to Kafka. */
    @Configuration
    @EnableScheduling
    @ConditionalOnProperty(name = "urbanpulse.events.kafka.enabled", havingValue = "true")
    static class Enabled {

        @Bean
        NewTopic complaintEventsTopic(EventStreamingProperties props) {
            return TopicBuilder.name(props.getTopic()).partitions(props.getPartitions()).build();
        }

        @Bean
        OutboxRelay outboxRelay(OutboxEventRepository repository, KafkaTemplate<String, String> kafka,
                                EventStreamingProperties props) {
            return new OutboxRelay(repository, kafka, props);
        }
    }
}
