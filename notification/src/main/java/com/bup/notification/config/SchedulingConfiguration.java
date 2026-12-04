package com.bup.notification.config;

import org.springframework.context.annotation.*;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration
public class SchedulingConfiguration {
    @Bean
    public ThreadPoolTaskScheduler taskScheduler() {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setErrorHandler(
                error ->
                        org.slf4j.LoggerFactory.getLogger("notification.scheduler")
                                .error(
                                        "Scheduled operation failed type={}",
                                        error.getClass().getName()));
        return scheduler;
    }
}
