CREATE TABLE auction_status_history (
    id              uuid            PRIMARY KEY DEFAULT uuidv7(),
    auction_id      uuid            NOT NULL REFERENCES auctions (id),
    previous_status auction_status,
    new_status      auction_status  NOT NULL,
    reason          varchar(255),
    changed_by      uuid,
    changed_at      timestamptz     NOT NULL
);

CREATE INDEX idx_auction_status_history_auction ON auction_status_history (auction_id, changed_at, id);

INSERT INTO auction_status_history (auction_id, previous_status, new_status, reason, changed_by, changed_at)
SELECT id, NULL, status, 'RECORDED_BEFORE_HISTORY', NULL,
       COALESCE(cancelled_at, settled_at, updated_at)
FROM auctions
WHERE status <> 'CREATED';
