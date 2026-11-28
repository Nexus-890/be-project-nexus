package com.group5.commerceservice.shared.deadletter;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

public record DeadLetterReplayRequest(@Size(max = 100) List<@NotNull UUID> eventIds, boolean dryRun) {
}
