package com.killerprotocol.matchmaking.adapter.out.postgres;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.killerprotocol.matchmaking.application.port.out.UserAccountStore;
import com.killerprotocol.matchmaking.domain.exception.UsuarioYaExisteException;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.Role;
import com.killerprotocol.matchmaking.domain.model.UserAccount;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.context.annotation.Import;

@JdbcTest
@Import(PostgresUserAccountStore.class)
class PostgresUserAccountStoreTest {

    @Autowired
    private UserAccountStore accounts;

    @Test
    void savesAndFindsAccountUsingNormalizedEmailAndPlayerId() {
        UserAccount account = account("player-1", "player@example.com");
        accounts.save(account);

        assertThat(accounts.findByEmail("  PLAYER@EXAMPLE.COM "))
                .contains(account);
        assertThat(accounts.findByPlayerId(new PlayerId("player-1")))
                .contains(account);
    }

    @Test
    void rejectsDuplicateEmailOrPlayerIdFromDatabaseConstraints() {
        accounts.save(account("player-1", "player@example.com"));

        assertThatThrownBy(() -> accounts.save(account("player-2", "player@example.com")))
                .isInstanceOf(UsuarioYaExisteException.class);
        assertThatThrownBy(() -> accounts.save(account("player-1", "another@example.com")))
                .isInstanceOf(UsuarioYaExisteException.class);
    }

    private static UserAccount account(String playerId, String email) {
        return new UserAccount(
                new PlayerId(playerId),
                email,
                "$argon2id$test-hash",
                Role.CASUAL,
                Instant.parse("2026-12-01T10:15:30Z"));
    }
}
