package com.group5.auctionservice.auction;

import java.util.UUID;

public interface AuctionStatusRecorder {
    AuctionStatusRecorder NONE = (auctionId, from, to, actorId, reason) -> { };

    void record(UUID auctionId, AuctionStatus from, AuctionStatus to, UUID actorId, String reason);
}
