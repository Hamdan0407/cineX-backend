package com.bookmyshow.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.retry.interceptor.RetryInterceptorBuilder;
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
    public static final String SEARCH_QUEUE = "cinex.search.indexing";
    public static final String SEARCH_DLQ = "cinex.search.indexing.dlq";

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
    public Queue searchEventsQueue() {
        return QueueBuilder.durable(SEARCH_QUEUE)
                .withArgument("x-dead-letter-exchange", DLX_EXCHANGE)
                .withArgument("x-dead-letter-routing-key", SEARCH_DLQ)
                .build();
    }

    @Bean
    public Queue searchEventsDlq() { return QueueBuilder.durable(SEARCH_DLQ).build(); }

    @Bean
    public Binding aiEventsBinding(Queue aiEventsQueue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(aiEventsQueue).to(eventsExchange).with("#");
    }

    @Bean
    public Binding aiDlqBinding(Queue aiEventsDlq, DirectExchange deadLetterExchange) {
        return BindingBuilder.bind(aiEventsDlq).to(deadLetterExchange).with(AI_DLQ);
    }

    @Bean
    public Binding searchEventsBinding(Queue searchEventsQueue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(searchEventsQueue).to(eventsExchange).with("search.#");
    }

    @Bean
    public Binding searchDlqBinding(Queue searchEventsDlq, DirectExchange deadLetterExchange) {
        return BindingBuilder.bind(searchEventsDlq).to(deadLetterExchange).with(SEARCH_DLQ);
    }

    @Bean
    public MessageConverter jsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public SimpleRabbitListenerContainerFactory searchRabbitListenerContainerFactory(ConnectionFactory connectionFactory, MessageConverter messageConverter) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setMessageConverter(messageConverter);
        factory.setDefaultRequeueRejected(false);
        factory.setAdviceChain(RetryInterceptorBuilder.stateless().maxAttempts(3)
                .backOffOptions(1000, 2.0, 10000).build());
        return factory;
    }
}
