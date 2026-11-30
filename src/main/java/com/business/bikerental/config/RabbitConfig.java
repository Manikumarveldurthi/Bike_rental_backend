package com.business.bikerental.config;

import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Queue topology for asynchronous notifications. Consumers are implemented in Phase 6. */
@Configuration
public class RabbitConfig {
    public static final String NOTIFICATION_QUEUE = "notifications.queue";
    public static final String NOTIFICATION_DLQ = "notifications.dlq";

    @Bean
    Queue notificationQueue() {
        return QueueBuilder.durable(NOTIFICATION_QUEUE)
                .withArgument("x-dead-letter-exchange", "")
                .withArgument("x-dead-letter-routing-key", NOTIFICATION_DLQ)
                .build();
    }

    @Bean
    Queue notificationDeadLetterQueue() {
        return QueueBuilder.durable(NOTIFICATION_DLQ).build();
    }
}
