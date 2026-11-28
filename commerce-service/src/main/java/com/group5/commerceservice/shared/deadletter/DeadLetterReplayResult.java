package com.group5.commerceservice.shared.deadletter;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record DeadLetterReplayResult(boolean dryRun, int scanned, boolean truncated,
        List<DeadLetter> deadLetters, List<UUID> notFound) {

    public enum Status { FOUND, REPLAYED, FAILED, UNSUPPORTED_TOPIC }

    public record DeadLetter(UUID eventId, String eventType, String aggregateId, String originalTopic, String key,
            Instant failedAt, String exceptionMessage, int partition, long offset, Status status) {

        DeadLetter withStatus(Status next) {
            return new DeadLetter(eventId, eventType, aggregateId, originalTopic, key, failedAt, exceptionMessage,
                    partition, offset, next);
        }
    }
}
