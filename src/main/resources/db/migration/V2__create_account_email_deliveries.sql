CREATE TABLE account_email_deliveries (
    message_id VARCHAR(100) PRIMARY KEY,
    template VARCHAR(30) NOT NULL,
    recipient VARCHAR(320) NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
