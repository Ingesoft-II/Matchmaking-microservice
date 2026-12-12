package com.killerprotocol.matchmaking.adapter.out.progress;

import static org.assertj.core.api.Assertions.assertThat;

import com.killerprotocol.matchmaking.application.port.out.RatingProvider;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MeteredRatingProviderTest {

    private List<PlayerId> llamadasAlDelegate;
    private MeteredRatingProvider medidor;

    @BeforeEach
    void inicializar() {
        llamadasAlDelegate = new ArrayList<>();
        RatingProvider delegate = playerId -> {
            llamadasAlDelegate.add(playerId);
            return 1500;
        };
        medidor = new MeteredRatingProvider(delegate);
    }

    @Test
    void cuentaTodasLasLlamadasYLasDesglosaPorJugador() {
        PlayerId p1 = new PlayerId("p-1");
        PlayerId p2 = new PlayerId("p-2");

        medidor.ratingOf(p1);
        medidor.ratingOf(p1);
        medidor.ratingOf(p2);

        assertThat(medidor.totalLlamadas()).isEqualTo(3);
        assertThat(medidor.llamadasDe(p1)).isEqualTo(2);
        assertThat(medidor.llamadasDe(p2)).isEqualTo(1);
        assertThat(medidor.llamadasDe(new PlayerId("desconocido"))).isZero();
        assertThat(llamadasAlDelegate).hasSize(3);
    }

    @Test
    void noAlterElResultadoDelProveedorDelegado() {
        int rating = medidor.ratingOf(new PlayerId("p-1"));

        assertThat(rating).isEqualTo(1500);
        assertThat(medidor.totalLlamadas()).isEqualTo(1);
        assertThat(llamadasAlDelegate).extracting(PlayerId::value).containsExactly("p-1");
    }

    @Test
    void reiniciarDejaLosContadoresEnCero() {
        medidor.ratingOf(new PlayerId("p-1"));
        assertThat(medidor.totalLlamadas()).isEqualTo(1);

        medidor.reiniciar();

        assertThat(medidor.totalLlamadas()).isZero();
        assertThat(medidor.llamadasDe(new PlayerId("p-1"))).isZero();
    }
}