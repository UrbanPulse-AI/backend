package com.urbanpulse.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
@EnableConfigurationProperties(LlmProperties.class)
public class LlmConfig {

    @Bean
    LlmClassifier llmClassifier(LlmProperties props, ObjectMapper mapper) {
        return new GeminiClassifier(props, mapper, Clock.systemUTC());
    }
}
