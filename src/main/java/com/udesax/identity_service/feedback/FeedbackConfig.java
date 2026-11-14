package com.udesax.identity_service.feedback;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class FeedbackConfig {
    @Bean
    public Clock feedbackClock() {
        return Clock.systemUTC();
    }
}
