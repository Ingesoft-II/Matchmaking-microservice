package com.killerprotocol.matchmaking.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.killerprotocol.matchmaking.application.port.out.EventPublisher;
import com.killerprotocol.matchmaking.application.port.out.MatchmakingStore;
import com.killerprotocol.matchmaking.domain.exception.AccesoDenegadoException;
import com.killerprotocol.matchmaking.domain.exception.TicketConflictException;
import com.killerprotocol.matchmaking.domain.exception.TicketNoEncontradoException;
import com.killerprotocol.matchmaking.domain.exception.TransicionInvalidaException;
import com.killerprotocol.matchmaking.domain.model.GameMode;
import com.killerprotocol.matchmaking.domain.model.Party;
import com.killerprotocol.matchmaking.domain.model.PartyId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.model.TicketId;
import com.killerprotocol.matchmaking.domain.state.Cancelled;
import com.killerprotocol.matchmaking.domain.state.Expired;
import com.killerprotocol.matchmaking.domain.state.Matched;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CancelServiceTest {

    private static final Instant AHORA = Instant.parse("2026-10-16T22:10:00Z");

    private MatchmakingStore store;
    private EventPublisher events;
    private CancelService service;

    @BeforeEach
    void setUp() {
        store = mock(MatchmakingStore.class);
        events = mock(EventPublisher.class);
        service = new CancelService(store, events);
    }

    @Test
    void cancelarDesdeWaitingCancelaGuardaYPublicaEvento() {
        Ticket ticket = ticketWaiting("t-1");
        when(store.findById(new TicketId("t-1"))).thenReturn(Optional.of(ticket));

        Ticket resultado = service.cancel(new TicketId("t-1"), new PlayerId("p-1"));

        assertThat(resultado.estado().name()).isEqualTo("CANCELLED");
        verify(store).save(ticket);
        verify(events).ticketCancelado(ticket);
    }

    @Test
    void cancelarDesdeMatchedLanzaTransicionInvalidaYSinGuardar() {
        Ticket ticket = ticketWaiting("t-1");
        ticket.emparejar(new com.killerprotocol.matchmaking.domain.model.PartidaId("partida-1"));
        when(store.findById(new TicketId("t-1"))).thenReturn(Optional.of(ticket));

        assertThatThrownBy(() -> service.cancel(new TicketId("t-1"), new PlayerId("p-1")))
                .isInstanceOf(TransicionInvalidaException.class);

        verify(store, never()).save(any(Ticket.class));
        verify(events, never()).ticketCancelado(any(Ticket.class));
    }

    @Test
    void cancelarDesdeCancelledLanzaTransicionInvalidaYSinGuardar() {
        Ticket ticket = ticketWaiting("t-1");
        ticket.cambiarEstado(new Cancelled());
        when(store.findById(new TicketId("t-1"))).thenReturn(Optional.of(ticket));

        assertThatThrownBy(() -> service.cancel(new TicketId("t-1"), new PlayerId("p-1")))
                .isInstanceOf(TransicionInvalidaException.class);

        verify(store, never()).save(any(Ticket.class));
        verify(events, never()).ticketCancelado(any(Ticket.class));
    }

    @Test
    void cancelarDesdeExpiredLanzaTransicionInvalidaYSinGuardar() {
        Ticket ticket = ticketWaiting("t-1");
        ticket.cambiarEstado(new Expired());
        when(store.findById(new TicketId("t-1"))).thenReturn(Optional.of(ticket));

        assertThatThrownBy(() -> service.cancel(new TicketId("t-1"), new PlayerId("p-1")))
                .isInstanceOf(TransicionInvalidaException.class);

        verify(store, never()).save(any(Ticket.class));
        verify(events, never()).ticketCancelado(any(Ticket.class));
    }

    @Test
    void cancelarTicketInexistenteLanzaNoEncontrado() {
        TicketId id = new TicketId("t-missing");
        when(store.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.cancel(id, new PlayerId("p-1")))
                .isInstanceOf(TicketNoEncontradoException.class);

        verify(store, never()).save(any(Ticket.class));
    }

    @Test
    void cancelarTicketAjenoLanzaAccesoDenegado() {
        Ticket ticket = ticketWaiting("t-1");
        when(store.findById(new TicketId("t-1"))).thenReturn(Optional.of(ticket));

        assertThatThrownBy(() -> service.cancel(new TicketId("t-1"), new PlayerId("p-99")))
                .isInstanceOf(AccesoDenegadoException.class);

        verify(store, never()).save(any(Ticket.class));
        verify(events, never()).ticketCancelado(any(Ticket.class));
    }

    @Test
    void cancelarConConflictoDeVersionPropagaTicketConflict() {
        Ticket ticket = ticketWaiting("t-1");
        when(store.findById(new TicketId("t-1"))).thenReturn(Optional.of(ticket));
        doThrow(new TicketConflictException("El ticket fue emparejado concurrently"))
                .when(store).save(ticket);

        assertThatThrownBy(() -> service.cancel(new TicketId("t-1"), new PlayerId("p-1")))
                .isInstanceOf(TicketConflictException.class);

        verify(events, never()).ticketCancelado(any(Ticket.class));
    }

    // -- utilidades -----------------------------------------------------------

    private Ticket ticketWaiting(String id) {
        return new Ticket(new TicketId(id),
                new Party(new PartyId("party-" + id), List.of(new PlayerId("p-1"))),
                GameMode.RANKED, "sa-east", 40, AHORA);
    }
}