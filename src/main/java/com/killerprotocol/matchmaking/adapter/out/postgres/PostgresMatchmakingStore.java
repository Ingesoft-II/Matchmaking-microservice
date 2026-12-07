package com.killerprotocol.matchmaking.adapter.out.postgres;

import com.killerprotocol.matchmaking.application.port.out.MatchmakingStore;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.PartidaId;
import com.killerprotocol.matchmaking.domain.model.Party;
import com.killerprotocol.matchmaking.domain.model.PartyId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.model.TicketId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class PostgresMatchmakingStore implements MatchmakingStore {

    private static final String TICKET_COLUMNS = """
            SELECT ticket_id, party_id, mode, region, latency_ms, rating, status, match_id, created_at
            FROM tickets
            """;

    private static final RowMapper<TicketRow> TICKET_ROW_MAPPER = PostgresMatchmakingStore::mapTicketRow;

    private final JdbcTemplate jdbcTemplate;
    private final ConcurrentMap<PartidaId, Partida> matches = new ConcurrentHashMap<>();

    public PostgresMatchmakingStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional
    public void save(Ticket ticket) {
        int updated = jdbcTemplate.update("""
                UPDATE tickets
                SET party_id = ?, mode = ?, region = ?, latency_ms = ?, rating = ?, status = ?, match_id = ?
                WHERE ticket_id = ?
                """,
                ticket.party().id().value(),
                ticket.mode().name(),
                ticket.region(),
                ticket.latencyMs(),
                ticket.rating(),
                ticket.estado().name(),
                ticket.partidaId() == null ? null : ticket.partidaId().value(),
                ticket.id().value());

        if (updated == 0) {
            jdbcTemplate.update("""
                    INSERT INTO tickets
                        (ticket_id, party_id, mode, region, latency_ms, rating, status, match_id, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    ticket.id().value(),
                    ticket.party().id().value(),
                    ticket.mode().name(),
                    ticket.region(),
                    ticket.latencyMs(),
                    ticket.rating(),
                    ticket.estado().name(),
                    ticket.partidaId() == null ? null : ticket.partidaId().value(),
                    Timestamp.from(ticket.createdAt()));
        }

        jdbcTemplate.update("DELETE FROM ticket_players WHERE ticket_id = ?", ticket.id().value());
        for (int index = 0; index < ticket.party().members().size(); index++) {
            jdbcTemplate.update("""
                    INSERT INTO ticket_players (ticket_id, member_order, player_id)
                    VALUES (?, ?, ?)
                    """,
                    ticket.id().value(),
                    index,
                    ticket.party().members().get(index).value());
        }
    }

    @Override
    public List<Ticket> findWaiting(GameMode mode) {
        return findWaiting(mode, null);
    }

    @Override
    public List<Ticket> findWaiting(GameMode mode, String region) {
        String normalizedRegion = region == null ? null : region.trim().toLowerCase(Locale.ROOT);
        List<TicketRow> rows;
        if (normalizedRegion == null) {
            rows = jdbcTemplate.query(TICKET_COLUMNS + """
                    WHERE status = 'WAITING' AND mode = ?
                    ORDER BY created_at, ticket_id
                    """,
                    TICKET_ROW_MAPPER,
                    mode == null ? null : mode.name());
        } else {
            rows = jdbcTemplate.query(TICKET_COLUMNS + """
                    WHERE status = 'WAITING' AND mode = ? AND region = ?
                    ORDER BY created_at, ticket_id
                    """,
                    TICKET_ROW_MAPPER,
                    mode == null ? null : mode.name(),
                    normalizedRegion);
        }
        return loadTickets(rows);
    }

    @Override
    public Optional<Ticket> findById(TicketId id) {
        if (id == null) {
            return Optional.empty();
        }
        List<Ticket> tickets = loadTickets(jdbcTemplate.query(
                TICKET_COLUMNS + " WHERE ticket_id = ?",
                TICKET_ROW_MAPPER,
                id.value()));
        return tickets.stream().findFirst();
    }

    @Override
    public List<Ticket> findAll() {
        return loadTickets(jdbcTemplate.query(
                TICKET_COLUMNS + " ORDER BY created_at DESC, ticket_id",
                TICKET_ROW_MAPPER));
    }

    @Override
    public void saveMatch(Partida partida) {
        matches.put(partida.id(), partida);
    }

    @Override
    public Optional<Partida> findActiveMatch(PlayerId playerId) {
        return matches.values().stream()
                .filter(partida -> partida.teamA().players().contains(playerId)
                        || partida.teamB().players().contains(playerId))
                .findFirst();
    }

    private List<Ticket> loadTickets(List<TicketRow> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }

        List<String> ticketIds = rows.stream().map(TicketRow::ticketId).toList();
        String placeholders = String.join(",", Collections.nCopies(ticketIds.size(), "?"));
        List<TicketPlayerRow> playerRows = jdbcTemplate.query("""
                        SELECT ticket_id, player_id
                        FROM ticket_players
                        WHERE ticket_id IN (%s)
                        ORDER BY ticket_id, member_order
                        """.formatted(placeholders),
                (resultSet, rowNumber) -> new TicketPlayerRow(
                        resultSet.getString("ticket_id"),
                        new PlayerId(resultSet.getString("player_id"))),
                ticketIds.toArray());

        Map<String, List<PlayerId>> playersByTicket = new HashMap<>();
        for (TicketPlayerRow playerRow : playerRows) {
            playersByTicket.computeIfAbsent(playerRow.ticketId(), ignored -> new ArrayList<>())
                    .add(playerRow.playerId());
        }

        return rows.stream()
                .map(row -> restoreTicket(row, playersByTicket.getOrDefault(row.ticketId(), List.of())))
                .toList();
    }

    private static Ticket restoreTicket(TicketRow row, List<PlayerId> playerIds) {
        Ticket ticket = new Ticket(
                new TicketId(row.ticketId()),
                new Party(new PartyId(row.partyId()), playerIds),
                GameMode.valueOf(row.mode()),
                row.region(),
                row.latencyMs(),
                row.createdAt());
        if (row.rating() != null) {
            ticket.asignarRating(row.rating());
        }

        switch (row.status()) {
            case "WAITING" -> { }
            case "MATCHED" -> ticket.emparejar(new PartidaId(row.matchId()));
            case "CANCELLED" -> ticket.cancelar();
            case "EXPIRED" -> ticket.expirar();
            default -> throw new IllegalStateException("Estado de ticket persistido desconocido: " + row.status());
        }
        return ticket;
    }

    private static TicketRow mapTicketRow(ResultSet resultSet, int rowNumber) throws SQLException {
        return new TicketRow(
                resultSet.getString("ticket_id"),
                resultSet.getString("party_id"),
                resultSet.getString("mode"),
                resultSet.getString("region"),
                resultSet.getInt("latency_ms"),
                (Integer) resultSet.getObject("rating"),
                resultSet.getString("status"),
                resultSet.getString("match_id"),
                resultSet.getTimestamp("created_at").toInstant());
    }

    private record TicketRow(
            String ticketId,
            String partyId,
            String mode,
            String region,
            int latencyMs,
            Integer rating,
            String status,
            String matchId,
            Instant createdAt) { }

    private record TicketPlayerRow(String ticketId, PlayerId playerId) { }
}
