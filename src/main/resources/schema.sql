CREATE TABLE IF NOT EXISTS account_limits (
    account_id VARCHAR(64) NOT NULL,
    channel VARCHAR(10) NOT NULL CHECK (channel IN ('MOBILE', 'WEB', 'BRANCH')),
    daily_limit NUMERIC(19, 2) NOT NULL CHECK (daily_limit > 0),
    operation_limit NUMERIC(19, 2) NOT NULL CHECK (operation_limit > 0),
    PRIMARY KEY (account_id, channel),
    CHECK (operation_limit <= daily_limit)
);

CREATE TABLE IF NOT EXISTS daily_consumption (
    account_id VARCHAR(64) NOT NULL,
    channel VARCHAR(10) NOT NULL,
    business_date DATE NOT NULL,
    consumed NUMERIC(19, 2) NOT NULL CHECK (consumed >= 0),
    PRIMARY KEY (account_id, channel, business_date),
    FOREIGN KEY (account_id, channel) REFERENCES account_limits (account_id, channel)
);
