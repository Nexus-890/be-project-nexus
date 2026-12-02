package com.group5.auctionservice.auction;

import com.group5.auctionservice.auction.dto.AuctionStatusChangeResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class AuctionStatusHistory implements AuctionStatusRecorder {
    private final JdbcTemplate jdbc;
    private final Clock clock;

    @Override
    public void record(UUID auctionId, AuctionStatus from, AuctionStatus to, UUID actorId, String reason) {
        jdbc.update("""
                INSERT INTO auction_status_history (auction_id, previous_status, new_status, reason, changed_by, changed_at)
                VALUES (?, ?::auction_status, ?::auction_status, ?, ?, ?)
                """, auctionId, from == null ? null : from.name(), to.name(), reason, actorId,
                Timestamp.from(clock.instant().truncatedTo(ChronoUnit.MICROS)));
    }

    public List<AuctionStatusChangeResponse> find(UUID auctionId) {
        return jdbc.query("""
                SELECT id, previous_status::text AS previous_status, new_status::text AS new_status,
                       reason, changed_by, changed_at
                FROM auction_status_history WHERE auction_id = ? ORDER BY changed_at, id
                """, (rs, row) -> new AuctionStatusChangeResponse(
                rs.getObject("id", UUID.class),
                rs.getString("previous_status") == null ? null : AuctionStatus.valueOf(rs.getString("previous_status")),
                AuctionStatus.valueOf(rs.getString("new_status")),
                rs.getString("reason"),
                rs.getObject("changed_by", UUID.class),
                rs.getTimestamp("changed_at").toInstant()), auctionId);
    }
}
