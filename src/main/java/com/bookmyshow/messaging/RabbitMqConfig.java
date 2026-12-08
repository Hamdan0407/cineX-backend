package com.bookmyshow.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name = "cinex.rabbitmq.enabled", havingValue = "true")
public class RabbitMqConfig {

    public static final String EVENTS_EXCHANGE = "cinex.events";
    public static final String DLX_EXCHANGE = "cinex.events.dlx";
    public static final String AI_QUEUE = "cinex.ai.events";
    public static final String AI_DLQ = "cinex.ai.events.dlq";

    @Bean
    public TopicExchange eventsExchange() {
        return new TopicExchange(EVENTS_EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange deadLetterExchange() {
        return new DirectExchange(DLX_EXCHANGE, true, false);
    }

    @Bean
    public Queue aiEventsQueue() {
        return QueueBuilder.durable(AI_QUEUE)
                .withArgument("x-dead-letter-exchange", DLX_EXCHANGE)
                .withArgument("x-dead-letter-routing-key", AI_DLQ)
                .build();
    }

    @Bean
    public Queue aiEventsDlq() {
        return QueueBuilder.durable(AI_DLQ).build();
    }

    @Bean
    public Binding aiEventsBinding(Queue aiEventsQueue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(aiEventsQueue).to(eventsExchange).with("#");
    }

    @Bean
    public Binding aiDlqBinding(Queue aiEventsDlq, DirectExchange deadLetterExchange) {
        return BindingBuilder.bind(aiEventsDlq).to(deadLetterExchange).with(AI_DLQ);
    }

    @Bean
    public MessageConverter jsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }
}
