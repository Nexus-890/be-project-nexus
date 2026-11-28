package com.group5.commerceservice.shared.config;

import com.group5.common_events.EventEnvelope;
import com.group5.common_core.exception.DomainException;
import com.group5.commerceservice.shared.exception.CommerceErrorCode;
import org.springframework.util.backoff.FixedBackOff;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Map;

@Configuration(proxyBeanMethods = false)
public class CommerceKafkaConfiguration {

    public static final String DEAD_LETTER_TOPIC = "nexus.commerce.dlq";
    static final int MAX_RETRIES = 5;
    static final long INITIAL_RETRY_INTERVAL_MS = 1000L;
    static final long MAX_RETRY_INTERVAL_MS = 16000L;

    @Bean(defaultCandidate = false)
    DefaultKafkaProducerFactory<String, Object> commerceDeadLetterProducerFactory(
            KafkaProperties properties, ObjectProvider<JsonMapper> jsonMapper) {
        JacksonJsonSerializer<EventEnvelope<?>> json =
                new JacksonJsonSerializer<>(jsonMapper.getIfAvailable(JsonMapper::shared));
        json.setAddTypeInfo(false);
        DelegatingByTypeSerializer values = new DelegatingByTypeSerializer(Map.of(
                byte[].class, new ByteArraySerializer(), EventEnvelope.class, json));
        return new DefaultKafkaProducerFactory<>(properties.buildProducerProperties(), new StringSerializer(),
                values);
    }

    @Bean(defaultCandidate = false)
    KafkaTemplate<String, Object> commerceDeadLetterTemplate(
            @Qualifier("commerceDeadLetterProducerFactory") DefaultKafkaProducerFactory<String, Object> factory) {
        return new KafkaTemplate<>(factory);
    }

    @Bean(defaultCandidate = false)
    KafkaTemplate<byte[], byte[]> commerceDeadLetterReplayTemplate(KafkaProperties properties) {
        return new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(properties.buildProducerProperties(),
                new ByteArraySerializer(), new ByteArraySerializer()));
    }

    @Bean
    DeadLetterPublishingRecoverer commerceDeadLetterRecoverer(
            @Qualifier("commerceDeadLetterTemplate") KafkaTemplate<String, Object> template) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(template,
                (record, failure) -> new TopicPartition(DEAD_LETTER_TOPIC, -1));
        recoverer.setFailIfSendResultIsError(true);
        recoverer.setWaitForSendResultTimeout(Duration.ofSeconds(10));
        return recoverer;
    }

    @Bean
    CommonErrorHandler commerceEventErrorHandler(DeadLetterPublishingRecoverer commerceDeadLetterRecoverer) {
        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(MAX_RETRIES);
        backOff.setInitialInterval(INITIAL_RETRY_INTERVAL_MS);
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(MAX_RETRY_INTERVAL_MS);
        DefaultErrorHandler handler = new DefaultErrorHandler(commerceDeadLetterRecoverer, backOff);
        // Catalog outages are DomainException and must be retried. Invalid event identities are permanent.
        handler.addNotRetryableExceptions(IllegalArgumentException.class);
        handler.setBackOffFunction((record, failure) -> {
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                if (cause instanceof DomainException domain) {
                    boolean catalog = java.util.Set.of(CommerceErrorCode.CATALOG_UNAVAILABLE.code(),
                            CommerceErrorCode.INVALID_CATALOG_RESPONSE.code(), CommerceErrorCode.ITEM_UNAVAILABLE.code())
                            .contains(domain.getErrorCode());
                    return catalog ? backOff : new FixedBackOff(0, 0);
                }
            }
            return backOff;
        });
        return handler;
    }
}
