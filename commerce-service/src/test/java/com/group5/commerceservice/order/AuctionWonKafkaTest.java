package com.group5.commerceservice.order;

import com.group5.common_core.exception.DomainException;
import com.group5.common_events.*;
import com.group5.commerceservice.PostgresTestDatabase;
import com.group5.commerceservice.order.service.PricingService;
import com.group5.commerceservice.shared.config.CommerceKafkaConfiguration;
import com.group5.commerceservice.shared.deadletter.DeadLetterReplayRequest;
import com.group5.commerceservice.shared.deadletter.DeadLetterReplayResult;
import com.group5.commerceservice.shared.deadletter.DeadLetterReplayService;
import com.group5.commerceservice.shared.exception.CommerceErrorCode;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.AbstractMessageListenerContainer;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.*;

/** Production listener/factory and error handler on a real broker; PostgreSQL checks marker/order atomicity. */
@SpringBootTest(properties = {
        "spring.config.name=auction-won-kafka-test", "spring.config.import=",
        "spring.cloud.config.enabled=false", "spring.cloud.discovery.enabled=false",
        "spring.cloud.compatibility-verifier.enabled=false", "eureka.client.enabled=false",
        "nexus.outbox.relay.enabled=false", "nexus.cart.expiry-cron=-",
        "nexus.order.shipment-retry-interval=1h", "nexus.order.expiry-interval=1h",
        "management.tracing.export.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
        "spring.kafka.consumer.auto-offset-reset=earliest", "spring.kafka.consumer.enable-auto-commit=false",
        "spring.kafka.listener.ack-mode=record", "spring.kafka.listener.missing-topics-fatal=true",
        "nexus.security.jwt.issuer=user-service", "nexus.security.jwt.audience=nexus-services",
        "nexus.security.jwt.jwk-set-uri=http://127.0.0.1:1/.well-known/jwks.json"
})
@EmbeddedKafka(partitions = 1, topics = {Topics.AUCTION, Topics.PAYMENT, Topics.SHIPMENT, Topics.INVENTORY,
        Topics.COMMERCE, CommerceKafkaConfiguration.DEAD_LETTER_TOPIC}, bootstrapServersProperty = "spring.kafka.bootstrap-servers")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AuctionWonKafkaTest {
    private static final PostgresTestDatabase POSTGRES = new PostgresTestDatabase("postgres:18-alpine");
    private static final JsonMapper JSON = JsonMapper.shared();
    static { POSTGRES.start(); }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired private JdbcTemplate jdbc;
    @Autowired private KafkaListenerEndpointRegistry listeners;
    @Autowired private CommonErrorHandler commerceEventErrorHandler;
    @Autowired private DeadLetterReplayService replays;
    @Autowired @Qualifier(EventKafka.TEMPLATE) private KafkaTemplate<String, EventEnvelope<?>> events;
    @Autowired @Qualifier("kafkaTemplate") private KafkaTemplate<Object, Object> publicKafka;
    @MockitoBean private PricingService pricing;

    @Test
    void catalogOutageRetriesWithBackoffThenCreatesOneCostedOrderAndReplayNeedsNoCatalog() throws Exception {
        var won = AuctionSettlementTest.won();
        var event = event(won);
        var attempts = new CopyOnWriteArrayList<Long>();
        when(pricing.orderUnitCost(won.skuId(), won.productId())).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            attempts.add(System.nanoTime());
            if (attempts.size() < 3) throw new DomainException(CommerceErrorCode.CATALOG_UNAVAILABLE);
            return new BigDecimal("700000.00");
        });
        events.send(Topics.AUCTION, won.auctionId().toString(), event).get(10, TimeUnit.SECONDS);
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(processed(event.eventId())).isEqualTo(1));
        var container = (AbstractMessageListenerContainer<?, ?>) listeners.getListenerContainer(AuctionWonConsumer.CONSUMER);
        assertThat(container.getCommonErrorHandler()).isSameAs(commerceEventErrorHandler);
        assertThat(attempts).hasSize(3);
        assertThat(Duration.ofNanos(attempts.get(1) - attempts.get(0))).isGreaterThanOrEqualTo(Duration.ofMillis(900));
        assertThat(Duration.ofNanos(attempts.get(2) - attempts.get(1))).isGreaterThanOrEqualTo(Duration.ofMillis(1900));
        assertCost(won, "700000.00");
        doThrow(new DomainException(CommerceErrorCode.CATALOG_UNAVAILABLE)).when(pricing).orderUnitCost(won.skuId(), won.productId());
        events.send(Topics.AUCTION, won.auctionId().toString(), event).get(10, TimeUnit.SECONDS);
        var replay = event(won);
        events.send(Topics.AUCTION, won.auctionId().toString(), replay).get(10, TimeUnit.SECONDS);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(processed(replay.eventId())).isEqualTo(1));
        assertCost(won, "700000.00");
        verify(pricing, times(3)).orderUnitCost(won.skuId(), won.productId());
    }

    @Test
    void missingCostExhaustsRetriesIntoDurableDltAndTheOriginalEventCanBeReplayedAfterRepair() throws Exception {
        var won = AuctionSettlementTest.won();
        var event = event(won);
        doThrow(new DomainException(CommerceErrorCode.INVALID_CATALOG_RESPONSE)).when(pricing).orderUnitCost(won.skuId(), won.productId());
        var source = events.send(Topics.AUCTION, won.auctionId().toString(), event).get(10, TimeUnit.SECONDS).getRecordMetadata();
        var dead = deadLetter(event.eventId().toString(), false);
        assertThat(JSON.readTree(dead.value()).path("eventId").asString()).isEqualTo(event.eventId().toString());
        assertThat(header(dead, KafkaHeaders.DLT_ORIGINAL_TOPIC)).isEqualTo(Topics.AUCTION);
        assertThat(dead.key()).isEqualTo(won.auctionId().toString());
        assertThat(orderCount(won)).isZero();
        assertThat(processed(event.eventId())).isZero();
        verify(pricing, times(6)).orderUnitCost(won.skuId(), won.productId());
        try (var admin = AdminClient.create(Map.of("bootstrap.servers", events.getProducerFactory().getConfigurationProperties().get("bootstrap.servers")))) {
            await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
                var offset = admin.listConsumerGroupOffsets(AuctionWonConsumer.CONSUMER).partitionsToOffsetAndMetadata()
                        .get(5, TimeUnit.SECONDS).get(new TopicPartition(source.topic(), source.partition()));
                assertThat(offset).isNotNull();
                assertThat(offset.offset()).isGreaterThan(source.offset());
            });
        }
        var listed = replays.replay(new DeadLetterReplayRequest(List.of(event.eventId()), true), UUID.randomUUID());
        assertThat(listed.deadLetters()).singleElement().satisfies(letter -> {
            assertThat(letter.status()).isEqualTo(DeadLetterReplayResult.Status.FOUND);
            assertThat(letter.originalTopic()).isEqualTo(Topics.AUCTION);
            assertThat(letter.eventType()).isEqualTo("AuctionWon");
            assertThat(letter.key()).isEqualTo(won.auctionId().toString());
            assertThat(letter.exceptionMessage()).isNotBlank();
        });
        assertThat(orderCount(won)).isZero();

        doReturn(new BigDecimal("550000.00")).when(pricing).orderUnitCost(won.skuId(), won.productId());
        var unknown = UUID.randomUUID();
        var replayed = replays.replay(new DeadLetterReplayRequest(List.of(event.eventId(), unknown), false), UUID.randomUUID());
        assertThat(replayed.deadLetters()).extracting(DeadLetterReplayResult.DeadLetter::status)
                .containsExactly(DeadLetterReplayResult.Status.REPLAYED);
        assertThat(replayed.notFound()).containsExactly(unknown);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(processed(event.eventId())).isEqualTo(1));
        assertCost(won, "550000.00");
    }

    @Test
    void malformedJsonIsPreservedAsBytesAndTheDefaultStringProducerStillWorks() throws Exception {
        String key = UUID.randomUUID().toString();
        publicKafka.send(Topics.AUCTION, key, "invalid-json").get(10, TimeUnit.SECONDS);
        var dead = deadLetter(key, true);
        assertThat(dead.value()).isEqualTo("invalid-json");
        assertThat(header(dead, KafkaHeaders.DLT_ORIGINAL_TOPIC)).isEqualTo(Topics.AUCTION);
    }

    private ConsumerRecord<String, String> deadLetter(String identity, boolean keyOnly) {
        Object broker = events.getProducerFactory().getConfigurationProperties().get("bootstrap.servers");
        try (var consumer = new KafkaConsumer<String, String>(Map.of("bootstrap.servers", broker,
                ConsumerConfig.GROUP_ID_CONFIG, "commerce-dlt-test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"), new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(java.util.List.of(CommerceKafkaConfiguration.DEAD_LETTER_TOPIC));
            long deadline = System.nanoTime() + Duration.ofSeconds(55).toNanos();
            while (System.nanoTime() < deadline) {
                for (var record : consumer.poll(Duration.ofMillis(200))) {
                    if (keyOnly ? identity.equals(record.key()) : record.value().contains(identity)) return record;
                }
            }
        }
        throw new AssertionError("Missing durable dead letter: " + identity);
    }

    private void assertCost(AuctionWon won, String cost) {
        assertThat(orderCount(won)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT i.unit_cost_price FROM order_items i JOIN orders o ON o.id=i.order_id WHERE o.reference_id=?",
                BigDecimal.class, won.auctionId())).isEqualByComparingTo(cost);
    }
    private long orderCount(AuctionWon won) { return jdbc.queryForObject("SELECT count(*) FROM orders WHERE reference_id=?", Long.class, won.auctionId()); }
    private long processed(UUID event) { return jdbc.queryForObject("SELECT count(*) FROM processed_events WHERE event_id=? AND consumer=?", Long.class, event, AuctionWonConsumer.CONSUMER); }
    private static String header(ConsumerRecord<?, ?> record, String name) { return new String(record.headers().lastHeader(name).value(), StandardCharsets.UTF_8); }
    private static EventEnvelope<JsonNode> event(AuctionWon won) { return new EventEnvelope<>(UUID.randomUUID(), "AuctionWon", won.auctionId().toString(), Instant.now(), "cost-retry-test", JSON.valueToTree(won)); }
}
