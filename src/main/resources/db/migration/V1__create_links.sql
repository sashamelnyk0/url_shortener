CREATE TABLE links (
                       id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                       short_code    VARCHAR(16)  NOT NULL UNIQUE,   -- generated code OR custom alias
                       original_url  TEXT         NOT NULL,
                       created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
                       expires_at    TIMESTAMPTZ  NULL,              -- NULL = never expires
                       user_id       BIGINT       NULL
);

CREATE TABLE link_clicks (
                             short_code  VARCHAR(16) PRIMARY KEY,
                             clicks      BIGINT      NOT NULL DEFAULT 0
);