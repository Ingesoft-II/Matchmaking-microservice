package com.killerprotocol.matchmaking.domain.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.killerprotocol.matchmaking.domain.exception.PartidaInvalidaException;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Jugador;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.PartidaId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.ReglasAntiCheat;
import com.killerprotocol.matchmaking.domain.model.ServerInfo;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PartidaClasificatoriaBuilderTest {

    private static final Instant AHORA = Instant.parse("2026-10-16T22:10:00Z");
    private static final PartidaId ID = new PartidaId("m-77");
    private static final ServerInfo SERVIDOR =
            new ServerInfo("gs-12", "10.0.3.12", 27015, "token-gs-12");

    private static Jugador jugador(String id, int rating) {
        return new Jugador(new PlayerId(id), rating);
    }

    private static List<Jugador> diezJugadores() {
        List<Jugador> jugadores = new ArrayList<>();
        int[] ratings = {1600, 1550, 1500, 1450, 1400, 1350, 1300, 1250, 1200, 1150};
        for (int i = 0; i < ratings.length; i++) {
            jugadores.add(jugador("p-" + i, ratings[i]));
        }
        return jugadores;
    }

    private static PartidaBuilder builderCompleto(List<Jugador> jugadores) {
        return new PartidaClasificatoriaBuilder()
                .id(ID)
                .mode(GameMode.RANKED)
                .map("Bunker")
                .region("sa-east")
                .jugadores(jugadores)
                .server(SERVIDOR)
                .createdAt(AHORA);
    }

    @Test
    @DisplayName("10 jugadores, 5 por equipo, sin duplicados")
    void construyeDiezJugadoresRepartidosCincoYCinco() {
        Partida partida = builderCompleto(diezJugadores()).build();

        assertThat(partida.id()).isEqualTo(ID);
        assertThat(partida.modo()).isEqualTo(GameMode.RANKED);
        assertThat(partida.equipoA()).hasSize(Partida.TAMANO_EQUIPO);
        assertThat(partida.equipoB()).hasSize(Partida.TAMANO_EQUIPO);
        assertThat(partida.todosLosJugadores()).hasSize(Partida.TAMANO_PARTIDA);
        assertThat(partida.jugadoresA())
                .doesNotContainAnyElementsOf(partida.jugadoresB());
    }

    @Test
    @DisplayName("Reparto en serpiente A, B, B, A, A, B, B, A, A, B sobre ratings descendentes")
    void reparteEnSerpientePorRatingDescendente() {
        Partida partida = builderCompleto(diezJugadores()).build();

        assertThat(partida.equipoA())
                .extracting(Jugador::rating)
                .containsExactly(1600, 1450, 1400, 1250, 1200);
        assertThat(partida.equipoB())
                .extracting(Jugador::rating)
                .containsExactly(1550, 1500, 1350, 1300, 1150);
    }

    @Test
    @DisplayName("La serpiente minimiza la diferencia de rating entre equipos")
    void elRepartoEquilibraLaSumaDeRatings() {
        Partida partida = builderCompleto(diezJugadores()).build();

        int sumaA = partida.equipoA().stream().mapToInt(Jugador::rating).sum();
        int sumaB = partida.equipoB().stream().mapToInt(Jugador::rating).sum();

        assertThat(Math.abs(sumaA - sumaB)).isEqualTo(50);
    }

    @Test
    @DisplayName("Valores propios del modo (§10): tickRate 128, duración 2400 s, anti-cheat estricto")
    void fijaSusValoresPropios() {
        Partida partida = builderCompleto(diezJugadores()).build();

        assertThat(partida.tickRate()).isEqualTo(128);
        assertThat(partida.duracionEstimadaSeg()).isEqualTo(2400);
        assertThat(partida.reglasAntiCheat().estricto()).isTrue();
        assertThat(partida.tickRate()).isGreaterThan(120); // RNF_01
    }

    @Test
    @DisplayName("Respeta las indicaciones explícitas de modo, mapa, región, servidor y creación")
    void conservaLosDatosDelBuilder() {
        Partida partida = builderCompleto(diezJugadores()).build();

        assertThat(partida.mapa()).isEqualTo("Bunker");
        assertThat(partida.region()).isEqualTo("sa-east");
        assertThat(partida.servidor()).isEqualTo(SERVIDOR);
        assertThat(partida.creadaEn()).isEqualTo(AHORA);
    }

    @Test
    @DisplayName("Con equipos indicados explícitamente no reparte por su cuenta")
    void usaLosEquiposIndicadosExplicitamente() {
        List<Jugador> jugadores = diezJugadores();
        Partida partida = builderCompleto(jugadores)
                .teams(
                        new com.killerprotocol.matchmaking.domain.model.Team(
                                List.of(new PlayerId("p-9"), new PlayerId("p-8"),
                                        new PlayerId("p-7"), new PlayerId("p-6"),
                                        new PlayerId("p-5"))),
                        new com.killerprotocol.matchmaking.domain.model.Team(
                                List.of(new PlayerId("p-4"), new PlayerId("p-3"),
                                        new PlayerId("p-2"), new PlayerId("p-1"),
                                        new PlayerId("p-0"))))
                .build();

        assertThat(partida.equipoA())
                .extracting(Jugador::id)
                .containsExactly(new PlayerId("p-9"), new PlayerId("p-8"), new PlayerId("p-7"),
                        new PlayerId("p-6"), new PlayerId("p-5"));
        assertThat(partida.equipoB())
                .extracting(Jugador::id)
                .containsExactly(new PlayerId("p-4"), new PlayerId("p-3"), new PlayerId("p-2"),
                        new PlayerId("p-1"), new PlayerId("p-0"));
    }

    @Test
    @DisplayName("Un builder nuevo por partida no arrastra estado entre construcciones")
    void cadaBuilderEsIndependiente() {
        Partida primera = builderCompleto(diezJugadores()).build();
        Partida segunda = builderCompleto(diezJugadores()).build();

        assertThat(primera).isNotSameAs(segunda);
        assertThat(primera.equipoA()).isEqualTo(segunda.equipoA());
    }

    @Test
    @DisplayName("Valida: exige los datos básicos (§9: id, mapa, región, servidor, creación)")
    void validaLosDatosBasicos() {
        List<Jugador> jugadores = diezJugadores();

        assertThatThrownBy(() -> new PartidaClasificatoriaBuilder().mode(GameMode.RANKED)
                .map("Bunker").region("sa-east").jugadores(jugadores)
                .server(SERVIDOR).createdAt(AHORA).build())
                .isInstanceOf(PartidaInvalidaException.class);

        assertThatThrownBy(() -> builderCompleto(jugadores).map(" ").build())
                .isInstanceOf(PartidaInvalidaException.class);

        assertThatThrownBy(() -> builderCompleto(jugadores).region(null).build())
                .isInstanceOf(PartidaInvalidaException.class);

        assertThatThrownBy(() -> builderCompleto(jugadores).server(null).build())
                .isInstanceOf(PartidaInvalidaException.class);

        assertThatThrownBy(() -> builderCompleto(jugadores).createdAt(null).build())
                .isInstanceOf(PartidaInvalidaException.class);
    }

    @Test
    @DisplayName("Valida: exige exactamente 10 jugadores (§9)")
    void validaElTamanoDeJugadores() {
        List<Jugador> nueve = diezJugadores().subList(0, 9);
        List<Jugador> once = new ArrayList<>(diezJugadores());
        once.add(jugador("p-10", 1100));

        assertThatThrownBy(() -> builderCompleto(nueve).build())
                .isInstanceOf(PartidaInvalidaException.class);
        assertThatThrownBy(() -> builderCompleto(once).build())
                .isInstanceOf(PartidaInvalidaException.class);
        assertThatThrownBy(() -> builderCompleto(null).build())
                .isInstanceOf(PartidaInvalidaException.class);
    }

    @Test
    @DisplayName("Valida: en clasificatorio todos los jugadores deben tener rating (§6/§9)")
    void exigeRatingEnLosJugadores() {
        List<Jugador> sinRating = new ArrayList<>(diezJugadores());
        sinRating.set(3, new Jugador(new PlayerId("p-3"), null));

        assertThatThrownBy(() -> builderCompleto(sinRating).build())
                .isInstanceOf(PartidaInvalidaException.class);
    }

    @Test
    @DisplayName("Valida: el modo debe ser RANKED")
    void exigeModoRankedList() {
        assertThatThrownBy(() -> new PartidaClasificatoriaBuilder().mode(GameMode.ARCADE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Valida: un equipo con un jugador ajeno al grupo es inválido")
    void validaEquiposExplicitos() {
        List<Jugador> jugadores = diezJugadores();
        List<PlayerId> equipoA = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            equipoA.add(new PlayerId("p-" + i));
        }
        equipoA.set(4, new PlayerId("p-desconocido"));
        List<PlayerId> equipoB = new ArrayList<>();
        for (int i = 5; i < 10; i++) {
            equipoB.add(new PlayerId("p-" + i));
        }

        assertThatThrownBy(() -> builderCompleto(jugadores)
                .teams(new com.killerprotocol.matchmaking.domain.model.Team(equipoA),
                        new com.killerprotocol.matchmaking.domain.model.Team(equipoB))
                .build())
                .isInstanceOf(PartidaInvalidaException.class);
    }
}