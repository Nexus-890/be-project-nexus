package com.group5.commerceservice.shared.deadletter;

import com.group5.common_core.exception.DomainException;
import com.group5.common_events.Topics;
import com.group5.commerceservice.shared.config.CommerceKafkaConfiguration;
import com.group5.commerceservice.shared.deadletter.DeadLetterReplayResult.DeadLetter;
import com.group5.commerceservice.shared.deadletter.DeadLetterReplayResult.Status;
import com.group5.commerceservice.shared.exception.CommerceErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
public class DeadLetterReplayService {
    static final Set<String> REPLAYABLE_TOPICS = Set.of(Topics.AUCTION, Topics.PAYMENT, Topics.INVENTORY, Topics.SHIPMENT);
    static final int MAX_SCANNED_RECORDS = 1000;
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(10);
    private static final long SEND_TIMEOUT_SECONDS = 10;
    private static final int MAX_EXCEPTION_MESSAGE_LENGTH = 500;
    private static final String DLT_HEADER_PREFIX = KafkaHeaders.PREFIX + "dlt-";

    private final KafkaProperties properties;
    private final KafkaTemplate<byte[], byte[]> replayTemplate;
    private final JsonMapper mapper;

    public DeadLetterReplayService(KafkaProperties properties,
            @Qualifier("commerceDeadLetterReplayTemplate") KafkaTemplate<byte[], byte[]> replayTemplate,
            ObjectProvider<JsonMapper> mapper) {
        this.properties = properties;
        this.replayTemplate = replayTemplate;
        this.mapper = mapper.getIfAvailable(JsonMapper::shared);
    }

    public DeadLetterReplayResult replay(DeadLetterReplayRequest request, UUID actorId) {
        Set<UUID> wanted = request.eventIds() == null ? Set.of() : new LinkedHashSet<>(request.eventIds());
        if (!request.dryRun() && wanted.isEmpty()) {
            throw new DomainException(CommerceErrorCode.INVALID_DEAD_LETTER_REPLAY);
        }
        Scan scan = scan();
        List<DeadLetter> selected = new ArrayList<>();
        Set<UUID> found = new LinkedHashSet<>();
        for (Stored stored : scan.latest().values()) {
            DeadLetter letter = stored.letter();
            if (!wanted.isEmpty() && (letter.eventId() == null || !wanted.contains(letter.eventId()))) continue;
            if (letter.eventId() != null) found.add(letter.eventId());
            selected.add(request.dryRun() ? letter : republish(stored, actorId));
        }
        List<UUID> notFound = wanted.stream().filter(id -> !found.contains(id)).toList();
        return new DeadLetterReplayResult(request.dryRun(), scan.scanned(), scan.truncated(), selected, notFound);
    }

    private DeadLetter republish(Stored stored, UUID actorId) {
        DeadLetter letter = stored.letter();
        if (letter.originalTopic() == null || !REPLAYABLE_TOPICS.contains(letter.originalTopic())) {
            return letter.withStatus(Status.UNSUPPORTED_TOPIC);
        }
        RecordHeaders headers = new RecordHeaders();
        for (Header header : stored.record().headers()) {
            if (!header.key().startsWith(DLT_HEADER_PREFIX)) headers.add(header);
        }
        var replay = new ProducerRecord<>(letter.originalTopic(), null, stored.record().key(),
                stored.record().value(), headers);
        try {
            replayTemplate.send(replay).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            log.warn("DEAD_LETTER_REPLAYED eventId={} eventType={} topic={} dltOffset={}-{} actor={}",
                    letter.eventId(), letter.eventType(), letter.originalTopic(), letter.partition(), letter.offset(),
                    actorId);
            return letter.withStatus(Status.REPLAYED);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new DomainException(CommerceErrorCode.DEAD_LETTER_UNAVAILABLE);
        } catch (Exception failure) {
            log.error("DEAD_LETTER_REPLAY_FAILED eventId={} topic={} actor={}", letter.eventId(),
                    letter.originalTopic(), actorId, failure);
            return letter.withStatus(Status.FAILED);
        }
    }

    private Scan scan() {
        Map<String, Object> config = new HashMap<>(properties.buildConsumerProperties());
        config.remove(ConsumerConfig.GROUP_ID_CONFIG);
        config.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        try (var consumer = new KafkaConsumer<>(config, new ByteArrayDeserializer(), new ByteArrayDeserializer())) {
            List<TopicPartition> partitions = consumer
                    .partitionsFor(CommerceKafkaConfiguration.DEAD_LETTER_TOPIC, READ_TIMEOUT).stream()
                    .map(info -> new TopicPartition(info.topic(), info.partition())).toList();
            if (partitions.isEmpty()) throw new DomainException(CommerceErrorCode.DEAD_LETTER_UNAVAILABLE);
            consumer.assign(partitions);
            consumer.seekToBeginning(partitions);
            Map<TopicPartition, Long> end = consumer.endOffsets(partitions, READ_TIMEOUT);
            Map<String, Stored> latest = new LinkedHashMap<>();
            long deadline = System.nanoTime() + READ_TIMEOUT.toNanos();
            int scanned = 0;
            while (partitions.stream().anyMatch(partition -> consumer.position(partition, READ_TIMEOUT) < end.get(partition))) {
                if (System.nanoTime() > deadline) throw new DomainException(CommerceErrorCode.DEAD_LETTER_UNAVAILABLE);
                for (ConsumerRecord<byte[], byte[]> record : consumer.poll(Duration.ofMillis(200))) {
                    if (record.offset() >= end.get(new TopicPartition(record.topic(), record.partition()))) continue;
                    if (scanned == MAX_SCANNED_RECORDS) return new Scan(latest, scanned, true);
                    scanned++;
                    DeadLetter letter = describe(record);
                    String identity = letter.eventId() != null ? letter.eventId().toString()
                            : record.partition() + "-" + record.offset();
                    latest.remove(identity);
                    latest.put(identity, new Stored(record, letter));
                }
            }
            return new Scan(latest, scanned, false);
        } catch (KafkaException unavailable) {
            log.error("DEAD_LETTER_SCAN_FAILED topic={}", CommerceKafkaConfiguration.DEAD_LETTER_TOPIC, unavailable);
            throw new DomainException(CommerceErrorCode.DEAD_LETTER_UNAVAILABLE);
        }
    }

    private DeadLetter describe(ConsumerRecord<byte[], byte[]> record) {
        UUID eventId = null;
        String eventType = null;
        String aggregateId = null;
        if (record.value() != null) {
            try {
                JsonNode envelope = mapper.readTree(record.value());
                eventId = uuid(text(envelope, "eventId"));
                eventType = text(envelope, "eventType");
                aggregateId = text(envelope, "aggregateId");
            } catch (JacksonException unreadable) {
                log.debug("Dead letter {}-{} is not a JSON envelope", record.partition(), record.offset());
            }
        }
        String message = header(record, KafkaHeaders.DLT_EXCEPTION_MESSAGE);
        if (message != null && message.length() > MAX_EXCEPTION_MESSAGE_LENGTH) {
            message = message.substring(0, MAX_EXCEPTION_MESSAGE_LENGTH);
        }
        String key = record.key() == null ? null : new String(record.key(), StandardCharsets.UTF_8);
        return new DeadLetter(eventId, eventType, aggregateId, header(record, KafkaHeaders.DLT_ORIGINAL_TOPIC), key,
                Instant.ofEpochMilli(record.timestamp()), message, record.partition(), record.offset(), Status.FOUND);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isMissingNode() || value.isNull() ? null : value.asString();
    }

    private static UUID uuid(String value) {
        if (value == null) return null;
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static String header(ConsumerRecord<?, ?> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null || header.value() == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }

    private record Stored(ConsumerRecord<byte[], byte[]> record, DeadLetter letter) {
    }

    private record Scan(Map<String, Stored> latest, int scanned, boolean truncated) {
    }
}
