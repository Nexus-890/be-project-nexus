package com.group5.auctionservice.auction;

import com.group5.auctionservice.shared.exception.AuctionErrorCode;
import com.group5.common_core.exception.DomainException;
import com.group5.common_security.CurrentUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.group5.auctionservice.auction.AuctionStatus.*;

@Component
public class AuctionStateMachine {
    private static final Map<AuctionStatus, Set<AuctionStatus>> ALLOWED = Map.of(
            CREATED, Set.of(SCHEDULED, CANCELLED),
            SCHEDULED, Set.of(ACTIVE, CANCELLED),
            ACTIVE, Set.of(ENDED, CANCELLED),
            ENDED, Set.of(WON, FAILED, CANCELLED),
            WON, Set.of(SETTLED, CANCELLED),
            SETTLED, Set.of(PAYMENT_TIMEOUT),
            FAILED, Set.of(),
            PAYMENT_TIMEOUT, Set.of(WON),
            CANCELLED, Set.of()
    );

    private final AuctionStatusRecorder recorder;

    public AuctionStateMachine() {
        this(AuctionStatusRecorder.NONE);
    }

    @Autowired
    public AuctionStateMachine(AuctionStatusRecorder recorder) {
        this.recorder = recorder;
    }

    public boolean canTransition(AuctionStatus from, AuctionStatus to) {
        return ALLOWED.get(from).contains(to);
    }

    public void transition(Auction auction, AuctionStatus to) {
        transition(auction, to, null);
    }

    public void transition(Auction auction, AuctionStatus to, UUID actorId) {
        if (to == CANCELLED) {
            throw new DomainException(AuctionErrorCode.AUCTION_FORBIDDEN);
        }
        apply(auction, to, actorId, null);
    }

    public void cancel(Auction auction, CurrentUser actor) {
        cancel(auction, actor, null);
    }

    public void cancel(Auction auction, CurrentUser actor, String reason) {
        if (!actor.hasRole("ADMIN") && !(actor.hasRole("SELLER") && actor.id().equals(auction.getSellerId()))) {
            throw new DomainException(AuctionErrorCode.AUCTION_FORBIDDEN);
        }
        apply(auction, CANCELLED, actor.id(), reason);
    }

    boolean cancelForUnavailableStock(Auction auction) {
        return switch (auction.getStatus()) {
            case CREATED, SCHEDULED, ACTIVE -> {
                apply(auction, CANCELLED, null, "STOCK_UNAVAILABLE");
                yield true;
            }
            default -> false;
        };
    }

    void cancelUnscheduled(Auction auction) {
        if (auction.getStatus() != CREATED) {
            throw new DomainException(AuctionErrorCode.AUCTION_ILLEGAL_TRANSITION);
        }
        apply(auction, CANCELLED, null, "NOT_SCHEDULED");
    }

    private void apply(Auction auction, AuctionStatus to, UUID actorId, String reason) {
        AuctionStatus from = auction.getStatus();
        if (!canTransition(from, to)) {
            throw new DomainException(AuctionErrorCode.AUCTION_ILLEGAL_TRANSITION);
        }
        auction.setStatus(to);
        recorder.record(auction.getId(), from, to, actorId, reason);
    }
}
