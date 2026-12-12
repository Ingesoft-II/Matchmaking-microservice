package com.killerprotocol.matchmaking.domain.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.killerprotocol.matchmaking.domain.exception.PartidaInvalidaException;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Jugador;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.PartidaId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.ServerInfo;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PartidaArcadeBuilderTest {

    private static final Instant AHORA = Instant.parse("2026-10-16T22:10:00Z");
    private static final PartidaId ID = new PartidaId("m-78");
    private static final ServerInfo SERVIDOR =
            new ServerInfo("gs-13", "10.0.3.13", 27016, "token-gs-13");

    private static Jugador jugador(String id) {
        return new Jugador(new PlayerId(id), null);
    }

    private static List<Jugador> diezJugadores() {
        List<Jugador> jugadores = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            jugadores.add(jugador("p-" + i));
        }
        return jugadores;
    }

    private static PartidaBuilder builderCompleto(List<Jugador> jugadores) {
        return new PartidaArcadeBuilder()
                .id(ID)
                .mode(GameMode.ARCADE)
                .map("Arena")
                .region("sa-east")
                .jugadores(jugadores)
                .server(SERVIDOR)
                .createdAt(AHORA);
    }

    @Test
    @DisplayName("10 jugadores, 5 por equipo, en orden de llegada")
    void reparteEnOrdenDeLlegada() {
        Partida partida = builderCompleto(diezJugadores()).build();

        assertThat(partida.equipoA())
                .extracting(Jugador::id)
                .containsExactly(new PlayerId("p-0"), new PlayerId("p-1"),
                        new PlayerId("p-2"), new PlayerId("p-3"), new PlayerId("p-4"));
        assertThat(partida.equipoB())
                .extracting(Jugador::id)
                .containsExactly(new PlayerId("p-5"), new PlayerId("p-6"),
                        new PlayerId("p-7"), new PlayerId("p-8"), new PlayerId("p-9"));
        assertThat(partida.todosLosJugadores()).hasSize(Partida.TAMANO_PARTIDA);
    }

    @Test
    @DisplayName("No usa el rating: funciona con ratings nulos (RF_04)")
    void funcionaSinRating() {
        Partida partida = builderCompleto(diezJugadores()).build();

        assertThat(partida.equipoA()).allSatisfy(j -> assertThat(j.rating()).isNull());
        assertThat(partida.equipoB()).allSatisfy(j -> assertThat(j.rating()).isNull());
    }

    @Test
    @DisplayName("Valores propios del modo (§10): tickRate 128, duración 900 s, anti-cheat no estricto")
    void fijaSusValoresPropios() {
        Partida partida = builderCompleto(diezJugadores()).build();

        assertThat(partida.tickRate()).isEqualTo(128);
        assertThat(partida.duracionEstimadaSeg()).isEqualTo(900);
        assertThat(partida.reglasAntiCheat().estricto()).isFalse();
        assertThat(partida.tickRate()).isGreaterThan(120); // RNF_01
    }

    @Test
    @DisplayName("Respeta las indicaciones explícitas de modo, mapa, región, servidor y creación")
    void conservaLosDatosDelBuilder() {
        Partida partida = builderCompleto(diezJugadores()).build();

        assertThat(partida.id()).isEqualTo(ID);
        assertThat(partida.modo()).isEqualTo(GameMode.ARCADE);
        assertThat(partida.mapa()).isEqualTo("Arena");
        assertThat(partida.region()).isEqualTo("sa-east");
        assertThat(partida.servidor()).isEqualTo(SERVIDOR);
        assertThat(partida.creadaEn()).isEqualTo(AHORA);
    }

    @Test
    @DisplayName("Valida: exige los datos básicos y exactamente 10 jugadores (§9)")
    void validaSusEntradas() {
        List<Jugador> nueve = diezJugadores().subList(0, 9);
        List<Jugador> once = new ArrayList<>(diezJugadores());
        once.add(jugador("p-10"));

        assertThatThrownBy(() -> new PartidaArcadeBuilder().mode(GameMode.ARCADE)
                .map("Arena").region("sa-east").jugadores(diezJugadores())
                .server(SERVIDOR).createdAt(AHORA).build())
                .isInstanceOf(PartidaInvalidaException.class);

        assertThatThrownBy(() -> builderCompleto(nueve).build())
                .isInstanceOf(PartidaInvalidaException.class);
        assertThatThrownBy(() -> builderCompleto(once).build())
                .isInstanceOf(PartidaInvalidaException.class);
        assertThatThrownBy(() -> builderCompleto(null).build())
                .isInstanceOf(PartidaInvalidaException.class);
    }

    @Test
    @DisplayName("Valida: el modo debe ser ARCADE")
    void exigeModoArcade() {
        assertThatThrownBy(() -> new PartidaArcadeBuilder().mode(GameMode.RANKED))
                .isInstanceOf(IllegalArgumentException.class);
    }
}