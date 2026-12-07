package com.killerprotocol.matchmaking.adapter.out.postgres;

import com.killerprotocol.matchmaking.application.port.out.UserAccountStore;
import com.killerprotocol.matchmaking.domain.exception.UsuarioYaExisteException;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.Role;
import com.killerprotocol.matchmaking.domain.model.UserAccount;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Locale;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class PostgresUserAccountStore implements UserAccountStore {

    private static final RowMapper<UserAccount> USER_ACCOUNT_MAPPER = PostgresUserAccountStore::mapUserAccount;

    private final JdbcTemplate jdbcTemplate;

    public PostgresUserAccountStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void save(UserAccount account) {
        try {
            jdbcTemplate.update("""
                    INSERT INTO user_accounts (player_id, email, password_hash, role, created_at)
                    VALUES (?, ?, ?, ?, ?)
                    """,
                    account.playerId().value(),
                    account.email(),
                    account.passwordHash(),
                    account.role().name(),
                    Timestamp.from(account.createdAt()));
        } catch (DuplicateKeyException exception) {
            throw new UsuarioYaExisteException(
                    "El correo electrónico o el identificador de jugador ya está registrado.");
        }
    }

    @Override
    public Optional<UserAccount> findByEmail(String email) {
        if (email == null) {
            return Optional.empty();
        }
        return jdbcTemplate.query("""
                        SELECT player_id, email, password_hash, role, created_at
                        FROM user_accounts
                        WHERE email = ?
                        """,
                USER_ACCOUNT_MAPPER,
                email.trim().toLowerCase(Locale.ROOT)).stream().findFirst();
    }

    @Override
    public Optional<UserAccount> findByPlayerId(PlayerId playerId) {
        if (playerId == null) {
            return Optional.empty();
        }
        return jdbcTemplate.query("""
                        SELECT player_id, email, password_hash, role, created_at
                        FROM user_accounts
                        WHERE player_id = ?
                        """,
                USER_ACCOUNT_MAPPER,
                playerId.value()).stream().findFirst();
    }

    private static UserAccount mapUserAccount(ResultSet resultSet, int rowNumber) throws SQLException {
        return new UserAccount(
                new PlayerId(resultSet.getString("player_id")),
                resultSet.getString("email"),
                resultSet.getString("password_hash"),
                Role.valueOf(resultSet.getString("role")),
                resultSet.getTimestamp("created_at").toInstant());
    }
}
