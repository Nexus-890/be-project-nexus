ALTER TABLE auction_offers DROP CONSTRAINT auction_offers_auction_id_bidder_id_key;
CREATE UNIQUE INDEX uq_auction_invited_bidder ON auction_offers(auction_id, bidder_id)
    WHERE stock_ready OR status <> 'EXPIRED';
