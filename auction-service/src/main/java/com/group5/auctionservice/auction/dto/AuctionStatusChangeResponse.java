package com.group5.auctionservice.auction.dto;

import com.group5.auctionservice.auction.AuctionStatus;

import java.time.Instant;
import java.util.UUID;

public record AuctionStatusChangeResponse(
        UUID id,
        AuctionStatus previousStatus,
        AuctionStatus newStatus,
        String reason,
        UUID changedBy,
        Instant changedAt) {
}
