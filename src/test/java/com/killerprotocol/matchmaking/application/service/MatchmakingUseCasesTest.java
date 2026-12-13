package com.killerprotocol.matchmaking.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.killerprotocol.matchmaking.application.port.in.GetTicketUseCase;
import com.killerprotocol.matchmaking.application.port.out.MatchmakingStore;
import com.killerprotocol.matchmaking.application.port.out.RatingProvider;
import com.killerprotocol.matchmaking.domain.exception.AccesoDenegadoException;
import com.killerprotocol.matchmaking.domain.exception.JugadorOcupadoException;
import com.killerprotocol.matchmaking.domain.exception.TicketNoEncontradoException;
import com.killerprotocol.matchmaking.domain.exception.TransicionInvalidaException;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Party;
import com.killerprotocol.matchmaking.domain.model.PartyId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.model.TicketId;
import com.killerprotocol.matchmaking.domain.model.Partida;
import com.killerprotocol.matchmaking.domain.model.PartidaId;
import com.killerprotocol.matchmaking.domain.model.ServerInfo;
import com.killerprotocol.matchmaking.domain.state.Matched;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class MatchmakingUseCasesTest {

    @Test
    void crearTicketRankedConsultaRatingYGuardaElTicket() {
        MatchmakingStore store = mock(MatchmakingStore.class);
        RatingProvider ratings = mock(RatingProvider.class);
        when(ratings.ratingOf(new PlayerId("p-1"))).thenReturn(1200);
        when(ratings.ratingOf(new PlayerId("p-2"))).thenReturn(1000);
        FindMatchService service = new FindMatchService(store, ratings);
        PlayerId solicitante = new PlayerId("p-1");
        Party party = new Party(new PartyId("party-1"), List.of(new PlayerId("p-1"), new PlayerId("p-2")));

        Ticket created = service.findMatch(solicitante, party, GameMode.RANKED, "sa-east", 40);

        assertThat(created.rating()).isNull();
        assertThat(created.estado().name()).isEqualTo("WAITING");
        verify(store).save(created);
        verifyNoInteractions(ratings);
    }

    @Test
    void modoInvalidoFallaAntesDeGuardarTicket() {
        MatchmakingStore store = mock(MatchmakingStore.class);
        RatingProvider ratings = mock(RatingProvider.class);
        FindMatchService service = new FindMatchService(store, ratings);
        PlayerId solicitante = new PlayerId("p-1");
        Party party = new Party(new PartyId("party-1"), List.of(new PlayerId("p-1")));

        assertThatThrownBy(() -> service.findMatch(solicitante, party, null, "sa-east", 40))
                .isInstanceOf(IllegalArgumentException.class);

        verify(store, never()).save(org.mockito.ArgumentMatchers.any(Ticket.class));
        verifyNoInteractions(ratings);
    }

    @Test
    void solicitarConMiembroOcupadoFallaCon409() {
        MatchmakingStore store = mock(MatchmakingStore.class);
        RatingProvider ratings = mock(RatingProvider.class);
        FindMatchService service = new FindMatchService(store, ratings);
        PlayerId solicitante = new PlayerId("p-1");
        Party party = new Party(new PartyId("party-1"), List.of(new PlayerId("p-1"), new PlayerId("p-2")));
        Ticket ocupado = new Ticket(new TicketId("t-ocupado"),
                new Party(new PartyId("party-ocupado"), List.of(new PlayerId("p-2"))),
                GameMode.RANKED, "sa-east", 40, java.time.Instant.now());
        when(store.findActiveTicketOf(new PlayerId("p-2"))).thenReturn(Optional.of(ocupado));

        assertThatThrownBy(() -> service.findMatch(solicitante, party, GameMode.RANKED, "sa-east", 40))
                .isInstanceOf(JugadorOcupadoException.class);

        verify(store, never()).save(org.mockito.ArgumentMatchers.any(Ticket.class));
    }

    @Test
    void consultarTicketBuscaPorIdYDevuelveElResultadoDelRepositorio() {
        MatchmakingStore store = mock(MatchmakingStore.class);
        TicketId id = new TicketId("ticket-1");
        Party party = new Party(new PartyId("party-1"), List.of(new PlayerId("p-1")));
        Ticket expected = new Ticket(id, party, GameMode.RANKED, "sa-east", 40,
                java.time.Instant.parse("2026-12-11T10:00:00Z"));
        when(store.findById(id)).thenReturn(Optional.of(expected));
        GetTicketService service = new GetTicketService(store);

        GetTicketUseCase.TicketView result = service.get(id, new PlayerId("p-1"));

        assertThat(result.ticketId()).isEqualTo("ticket-1");
        assertThat(result.estado()).isEqualTo("WAITING");
        assertThat(result.mode()).isEqualTo(GameMode.RANKED);
        assertThat(result.region()).isEqualTo("sa-east");
        assertThat(result.createdAt()).isEqualTo(java.time.Instant.parse("2026-12-11T10:00:00Z"));
        verify(store).findById(id);
    }

    @Test
    void consultarTicketMatchedExponePartidaIdYServidor() {
        MatchmakingStore store = mock(MatchmakingStore.class);
        TicketId id = new TicketId("t-1");
        Party party = new Party(new PartyId("party-1"), List.of(new PlayerId("p-1")));
        Ticket emparejado = Ticket.fromStored(id, party, GameMode.RANKED, "sa-east", 40,
                java.time.Instant.parse("2026-12-11T10:00:00Z"), 1200, new Matched(),
                new PartidaId("m-77"), 3);
        when(store.findById(id)).thenReturn(Optional.of(emparejado));

        Partida partida = mock(Partida.class);
        when(partida.id()).thenReturn(new PartidaId("m-77"));
        when(partida.servidor()).thenReturn(new ServerInfo("gs-12", "10.0.3.12", 27015, "token-1"));
        when(store.findActiveMatch(new PlayerId("p-1"))).thenReturn(Optional.of(partida));

        GetTicketService service = new GetTicketService(store);

        GetTicketUseCase.TicketView view = service.get(id, new PlayerId("p-1"));

        assertThat(view.estado()).isEqualTo("MATCHED");
        assertThat(view.partidaId()).isEqualTo("m-77");
        assertThat(view.servidor()).isNotNull();
        assertThat(view.servidor().host()).isEqualTo("10.0.3.12");
        assertThat(view.servidor().port()).isEqualTo(27015);
    }

    @Test
    void consultarTicketInexistentePropagaNotFoundYConservaLaInteraccion() {
        MatchmakingStore store = mock(MatchmakingStore.class);
        TicketId id = new TicketId("missing");
        when(store.findById(id)).thenReturn(Optional.empty());
        GetTicketService service = new GetTicketService(store);

        assertThatThrownBy(() -> service.get(id, new PlayerId("p-1")))
                .isInstanceOf(TicketNoEncontradoException.class);

        verify(store).findById(id);
    }

    @Test
    void consultarTicketAjenoLanzaAccesoDenegado() {
        MatchmakingStore store = mock(MatchmakingStore.class);
        Ticket esperado = new Ticket(new TicketId("t-1"),
                new Party(new PartyId("party-1"), List.of(new PlayerId("p-1"))),
                GameMode.RANKED, "sa-east", 40, java.time.Instant.now());
        when(store.findById(new TicketId("t-1"))).thenReturn(Optional.of(esperado));
        GetTicketService service = new GetTicketService(store);

        assertThatThrownBy(() -> service.get(new TicketId("t-1"), new PlayerId("p-99")))
                .isInstanceOf(AccesoDenegadoException.class);
    }

    @Test
    void cancelarTicketAjenoLanzaAccesoDenegado() {
        MatchmakingStore store = mock(MatchmakingStore.class);
        Ticket esperado = new Ticket(new TicketId("t-1"),
                new Party(new PartyId("party-1"), List.of(new PlayerId("p-1"))),
                GameMode.RANKED, "sa-east", 40, java.time.Instant.now());
        when(store.findById(new TicketId("t-1"))).thenReturn(Optional.of(esperado));
        CancelService service = new CancelService(store);

        assertThatThrownBy(() -> service.cancel(new TicketId("t-1"), new PlayerId("p-99")))
                .isInstanceOf(AccesoDenegadoException.class);

        verify(store, never()).save(org.mockito.ArgumentMatchers.any(Ticket.class));
    }

    @Test
    void cancelarTicketWaitingLoCancelaYGuarda() {
        MatchmakingStore store = mock(MatchmakingStore.class);
        Ticket esperado = new Ticket(new TicketId("t-1"),
                new Party(new PartyId("party-1"), List.of(new PlayerId("p-1"))),
                GameMode.RANKED, "sa-east", 40, java.time.Instant.now());
        when(store.findById(new TicketId("t-1"))).thenReturn(Optional.of(esperado));
        CancelService service = new CancelService(store);

        Ticket cancelado = service.cancel(new TicketId("t-1"), new PlayerId("p-1"));

        assertThat(cancelado.estado().name()).isEqualTo("CANCELLED");
        verify(store).save(cancelado);
    }

    @Test
    void cancelarTicketNoWaitingLanzaTransicionInvalida() {
        MatchmakingStore store = mock(MatchmakingStore.class);
        Ticket esperado = new Ticket(new TicketId("t-1"),
                new Party(new PartyId("party-1"), List.of(new PlayerId("p-1"))),
                GameMode.RANKED, "sa-east", 40, java.time.Instant.now());
        esperado.cambiarEstado(new Matched());
        when(store.findById(new TicketId("t-1"))).thenReturn(Optional.of(esperado));
        CancelService service = new CancelService(store);

        assertThatThrownBy(() -> service.cancel(new TicketId("t-1"), new PlayerId("p-1")))
                .isInstanceOf(TransicionInvalidaException.class);

        verify(store, never()).save(org.mockito.ArgumentMatchers.any(Ticket.class));
    }
}
