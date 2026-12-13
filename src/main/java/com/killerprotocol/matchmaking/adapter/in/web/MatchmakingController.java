package com.killerprotocol.matchmaking.adapter.in.web;

import com.killerprotocol.matchmaking.adapter.in.web.dto.CreateTicketRequest;
import com.killerprotocol.matchmaking.adapter.in.web.dto.PartidaResponse;
import com.killerprotocol.matchmaking.adapter.in.web.dto.TicketResponse;
import com.killerprotocol.matchmaking.application.port.in.CancelUseCase;
import com.killerprotocol.matchmaking.application.port.in.FindMatchUseCase;
import com.killerprotocol.matchmaking.application.port.in.GetTicketUseCase;
import com.killerprotocol.matchmaking.application.port.in.ReconnectUseCase;
import com.killerprotocol.matchmaking.domain.exception.AccesoDenegadoException;
import com.killerprotocol.matchmaking.domain.exception.PartidaNoActivaException;
import com.killerprotocol.matchmaking.domain.model.Party;
import com.killerprotocol.matchmaking.domain.model.PartyId;
import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.model.TicketId;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/matchmaking")
public class MatchmakingController {

    private final FindMatchUseCase findMatch;
    private final GetTicketUseCase getTicket;
    private final CancelUseCase cancel;
    private final ReconnectUseCase reconnect;

    public MatchmakingController(FindMatchUseCase findMatch, GetTicketUseCase getTicket,
                                 CancelUseCase cancel, ReconnectUseCase reconnect) {
        this.findMatch = findMatch;
        this.getTicket = getTicket;
        this.cancel = cancel;
        this.reconnect = reconnect;
    }

    @PostMapping("/tickets")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public TicketResponse enqueue(@Valid @RequestBody CreateTicketRequest request, Authentication authentication) {
        List<PlayerId> miembros = request.members().stream().map(PlayerId::new).toList();
        PlayerId solicitante = requireMiembro(miembros, authentication);
        Party party = new Party(new PartyId("party-" + UUID.randomUUID()), miembros);
        Ticket ticket = findMatch.findMatch(solicitante, party, request.mode(), request.region(),
                request.latencyMs());
        return TicketResponse.from(ticket);
    }

    @GetMapping("/tickets/{ticketId}")
    public TicketResponse get(@PathVariable String ticketId, Authentication authentication) {
        PlayerId solicitante = new PlayerId(authentication.getName());
        return TicketResponse.from(getTicket.get(new TicketId(ticketId), solicitante));
    }

    @DeleteMapping("/tickets/{ticketId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@PathVariable String ticketId, Authentication authentication) {
        PlayerId solicitante = new PlayerId(authentication.getName());
        cancel.cancel(new TicketId(ticketId), solicitante);
    }

    @GetMapping("/players/me/active-match")
    public PartidaResponse activeMatch(Authentication authentication) {
        PlayerId solicitante = new PlayerId(authentication.getName());
        return reconnect.reconnect(solicitante)
                .map(PartidaResponse::from)
                .orElseThrow(() -> new PartidaNoActivaException(solicitante.value()));
    }

    private PlayerId requireMiembro(List<PlayerId> miembros, Authentication authentication) {
        PlayerId solicitante = new PlayerId(authentication.getName());
        if (!miembros.contains(solicitante)) {
            throw new AccesoDenegadoException(
                    "El jugador " + solicitante.value() + " debe ser miembro de la lista 'members' del ticket.");
        }
        return solicitante;
    }
}
