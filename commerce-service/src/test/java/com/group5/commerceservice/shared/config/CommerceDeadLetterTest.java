package com.group5.commerceservice.shared.config;

import com.group5.common_events.EventEnvelope;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.mock.MockProducerFactory;
import org.springframework.kafka.support.KafkaHeaders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommerceDeadLetterTest {
    private final CommerceKafkaConfiguration configuration = new CommerceKafkaConfiguration();
    private final JsonMapper mapper = JsonMapper.shared();

    @Test
    void aFailedEventIsPublishedToTheCommerceDeadLetterTopicAsJsonWithItsSource() {
        Fixture fixture = new Fixture();
        UUID order = UUID.randomUUID();
        EventEnvelope<JsonNode> event = new EventEnvelope<>(UUID.randomUUID(), "OrderPaid", order.toString(),
                Instant.parse("2026-11-11T03:00:00Z"), "trace-dlt", mapper.readTree("{\"orderId\":\"" + order + "\"}"));
        ConsumerRecord<String, Object> record = new ConsumerRecord<>("nexus.commerce.events", 0, 7L,
                order.toString(), event);

        fixture.recoverer.accept(record, null, new IllegalStateException("reservation cannot be confirmed"));

        var published = fixture.producer.history().getFirst();
        assertThat(published.topic()).isEqualTo("nexus.commerce.dlq");
        assertThat(published.key()).isEqualTo(order.toString());
        byte[] json = fixture.factory.getValueSerializer().serialize(published.topic(), published.value());
        assertThat(mapper.readTree(json).get("eventId").asString()).isEqualTo(event.eventId().toString());
        assertThat(text(published.headers().lastHeader(KafkaHeaders.DLT_ORIGINAL_TOPIC).value()))
                .isEqualTo("nexus.commerce.events");
        assertThat(text(published.headers().lastHeader(KafkaHeaders.DLT_EXCEPTION_MESSAGE).value()))
                .contains("reservation cannot be confirmed");
    }

    @Test
    void aDeadLetterThatCannotBeWrittenThrowsSoTheOffsetIsNotCommitted() {
        Fixture fixture = new Fixture();
        fixture.producer.sendException = new KafkaException("dead letter topic unavailable");
        ConsumerRecord<String, Object> record = new ConsumerRecord<>("nexus.commerce.events", 0, 7L, "key",
                new byte[] {1, 2});

        assertThatThrownBy(() -> fixture.recoverer.accept(record, null, new IllegalStateException("failed")))
                .isInstanceOf(org.springframework.kafka.KafkaException.class);
    }

    @Test
    void catalogFailuresUseBackoffRatherThanBeingClassifiedAsPermanentDomainErrors() {
        var fixture = new Fixture();
        var errors = (org.springframework.kafka.listener.DefaultErrorHandler) configuration.commerceEventErrorHandler(fixture.recoverer);
        var record = new ConsumerRecord<String, Object>("nexus.auction.events", 0, 9L, "key", new byte[] {1, 2});
        var failure = new com.group5.common_core.exception.DomainException(
                com.group5.commerceservice.shared.exception.CommerceErrorCode.CATALOG_UNAVAILABLE);
        var consumer = org.mockito.Mockito.mock(org.apache.kafka.clients.consumer.Consumer.class);
        var container = org.mockito.Mockito.mock(org.springframework.kafka.listener.MessageListenerContainer.class);
        assertThat(errors.handleOne(failure, record, consumer, container)).isFalse();
        assertThat(fixture.producer.history()).isEmpty();
    }

    @Test
    void permanentBusinessFailuresGoDirectlyToDltWithoutBlockingOtherCommerceListeners() {
        var fixture = new Fixture();
        var errors = (org.springframework.kafka.listener.DefaultErrorHandler) configuration.commerceEventErrorHandler(fixture.recoverer);
        var record = new ConsumerRecord<String, Object>("nexus.commerce.events", 0, 12L, "key", new byte[] {1, 2});
        var failure = new com.group5.common_core.exception.DomainException(
                com.group5.commerceservice.shared.exception.CommerceErrorCode.INVALID_ORDER_REQUEST);
        assertThat(errors.handleOne(failure, record,
                org.mockito.Mockito.mock(org.apache.kafka.clients.consumer.Consumer.class),
                org.mockito.Mockito.mock(org.springframework.kafka.listener.MessageListenerContainer.class))).isTrue();
        assertThat(fixture.producer.history()).hasSize(1);
    }

    private static String text(byte[] value) {
        return new String(value, StandardCharsets.UTF_8);
    }

    private final class Fixture {
        private final DefaultKafkaProducerFactory<String, Object> factory =
                configuration.commerceDeadLetterProducerFactory(new KafkaProperties(),
                        new StaticListableBeanFactory().getBeanProvider(JsonMapper.class));
        private final MockProducer<String, Object> producer = new MockProducer<>(true, null,
                new StringSerializer(), factory.getValueSerializer());
        private final DeadLetterPublishingRecoverer recoverer = configuration.commerceDeadLetterRecoverer(
                new KafkaTemplate<>(new MockProducerFactory<>(() -> producer)));
    }
}
