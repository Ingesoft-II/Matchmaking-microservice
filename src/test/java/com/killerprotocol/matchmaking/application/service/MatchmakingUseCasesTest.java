package com.killerprotocol.matchmaking.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.killerprotocol.matchmaking.application.port.out.MatchmakingStore;
import com.killerprotocol.matchmaking.application.port.out.RatingProvider;
import com.killerprotocol.matchmaking.domain.exception.TicketNoEncontradoException;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Party;
import com.killerprotocol.matchmaking.domain.model.PartyId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.model.TicketId;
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
        Party party = new Party(new PartyId("party-1"), List.of(new PlayerId("p-1"), new PlayerId("p-2")));

        Ticket created = service.findMatch(party, GameMode.RANKED, "sa-east", 40);

        assertThat(created.rating()).isEqualTo(1100);
        verify(ratings).ratingOf(new PlayerId("p-1"));
        verify(ratings).ratingOf(new PlayerId("p-2"));
        verify(store).save(created);
    }

    @Test
    void modoInvalidoFallaAntesDeGuardarTicket() {
        MatchmakingStore store = mock(MatchmakingStore.class);
        RatingProvider ratings = mock(RatingProvider.class);
        FindMatchService service = new FindMatchService(store, ratings);
        Party party = new Party(new PartyId("party-1"), List.of(new PlayerId("p-1")));

        assertThatThrownBy(() -> service.findMatch(party, null, "sa-east", 40))
                .isInstanceOf(IllegalArgumentException.class);

        verify(store, never()).save(org.mockito.ArgumentMatchers.any(Ticket.class));
        verifyNoInteractions(ratings);
    }

    @Test
    void consultarTicketBuscaPorIdYDevuelveElResultadoDelRepositorio() {
        MatchmakingStore store = mock(MatchmakingStore.class);
        Ticket expected = mock(Ticket.class);
        TicketId id = new TicketId("ticket-1");
        when(store.findById(id)).thenReturn(Optional.of(expected));
        GetTicketService service = new GetTicketService(store);

        Ticket result = service.get(id);

        assertThat(result).isSameAs(expected);
        verify(store).findById(id);
    }

    @Test
    void consultarTicketInexistentePropagaNotFoundYConservaLaInteraccion() {
        MatchmakingStore store = mock(MatchmakingStore.class);
        TicketId id = new TicketId("missing");
        when(store.findById(id)).thenReturn(Optional.empty());
        GetTicketService service = new GetTicketService(store);

        assertThatThrownBy(() -> service.get(id)).isInstanceOf(TicketNoEncontradoException.class);

        verify(store).findById(id);
    }
}
