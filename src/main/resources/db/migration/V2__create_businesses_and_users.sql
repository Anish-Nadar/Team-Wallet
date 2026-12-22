CREATE TABLE businesses (
    id VARCHAR(64) PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE users (
    id VARCHAR(64) PRIMARY KEY,
    business_id VARCHAR(64) NOT NULL,
    email VARCHAR(254) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_users_business FOREIGN KEY (business_id) REFERENCES businesses (id),
    CONSTRAINT uk_users_email UNIQUE (email)
);

CREATE INDEX idx_users_business_id ON users (business_id);
