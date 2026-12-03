CREATE TABLE buyer_refund_accounts (
    buyer_id                 uuid PRIMARY KEY,
    bank_code                varchar(6) NOT NULL CHECK (bank_code ~ '^[0-9]{6}$'),
    account_number_encrypted text NOT NULL CHECK (length(account_number_encrypted) > 0),
    account_last4            char(4) NOT NULL CHECK (account_last4 ~ '^[0-9]{4}$'),
    account_holder_name      varchar(100) NOT NULL CHECK (length(btrim(account_holder_name)) > 0),
    version                  bigint NOT NULL DEFAULT 0 CHECK (version >= 0),
    created_at               timestamptz NOT NULL DEFAULT now(),
    updated_at               timestamptz NOT NULL DEFAULT now()
);

ALTER TABLE refunds
    ADD COLUMN recipient_bank_code         varchar(6),
    ADD COLUMN recipient_account_encrypted text,
    ADD COLUMN recipient_account_last4     char(4),
    ADD COLUMN recipient_holder_name       varchar(100),
    ADD CONSTRAINT refunds_recipient_check CHECK (
        (recipient_bank_code IS NULL AND recipient_account_encrypted IS NULL
            AND recipient_account_last4 IS NULL AND recipient_holder_name IS NULL)
        OR (recipient_bank_code ~ '^[0-9]{6}$' AND length(recipient_account_encrypted) > 0
            AND recipient_account_last4 ~ '^[0-9]{4}$' AND length(btrim(recipient_holder_name)) > 0)
    );
