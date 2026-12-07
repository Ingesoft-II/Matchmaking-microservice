CREATE TABLE IF NOT EXISTS tickets (
    ticket_id TEXT PRIMARY KEY,
    party_id TEXT NOT NULL,
    mode VARCHAR(32) NOT NULL CHECK (mode IN ('RANKED', 'ARCADE')),
    region TEXT NOT NULL,
    latency_ms INTEGER NOT NULL CHECK (latency_ms >= 0),
    rating INTEGER,
    status VARCHAR(32) NOT NULL CHECK (status IN ('WAITING', 'MATCHED', 'CANCELLED', 'EXPIRED')),
    match_id TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CHECK ((status = 'MATCHED' AND match_id IS NOT NULL)
        OR (status <> 'MATCHED' AND match_id IS NULL))
);

CREATE TABLE IF NOT EXISTS ticket_players (
    ticket_id TEXT NOT NULL REFERENCES tickets(ticket_id) ON DELETE CASCADE,
    member_order INTEGER NOT NULL CHECK (member_order >= 0),
    player_id TEXT NOT NULL,
    PRIMARY KEY (ticket_id, member_order),
    UNIQUE (ticket_id, player_id)
);
