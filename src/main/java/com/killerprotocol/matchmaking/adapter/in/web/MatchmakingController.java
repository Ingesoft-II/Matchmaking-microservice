package com.killerprotocol.matchmaking.adapter.in.web;

import com.killerprotocol.matchmaking.application.port.in.CancelUseCase;
import com.killerprotocol.matchmaking.application.port.in.FindMatchUseCase;
import com.killerprotocol.matchmaking.application.port.in.GetTicketUseCase;
import com.killerprotocol.matchmaking.application.port.in.ReconnectUseCase;
import com.killerprotocol.matchmaking.application.port.in.RunCycleUseCase;
import com.killerprotocol.matchmaking.domain.exception.AccesoDenegadoException;
import com.killerprotocol.matchmaking.domain.model.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/matchmaking")
public class MatchmakingController {
    private final FindMatchUseCase findMatch;
    private final RunCycleUseCase runCycle;
    private final GetTicketUseCase getTicket;
    private final CancelUseCase cancel;
    private final ReconnectUseCase reconnect;

    public MatchmakingController(FindMatchUseCase findMatch, RunCycleUseCase runCycle,
                                 GetTicketUseCase getTicket, CancelUseCase cancel,
                                 ReconnectUseCase reconnect) {
        this.findMatch = findMatch;
        this.runCycle = runCycle;
        this.getTicket = getTicket;
        this.cancel = cancel;
        this.reconnect = reconnect;
    }

    @PostMapping("/tickets")
    @ResponseStatus(HttpStatus.CREATED)
    public TicketView enqueue(@Valid @RequestBody FindMatchRequest request, Authentication authentication) {
        if (request.mode() == GameMode.RANKED && !hasRole(authentication, "ROLE_COMPETITIVO")) {
            throw new AccesoDenegadoException("Solo los jugadores competitivos pueden entrar a la cola clasificatoria.");
        }
        Party party = new Party(new PartyId("party-" + UUID.randomUUID()),
                request.playerIds().stream().map(PlayerId::new).toList());
        return TicketView.from(findMatch.findMatch(party, request.mode(), request.region(), request.latencyMs()));
    }

    @GetMapping("/tickets")
    public List<TicketView> list() {
        return getTicket.list().stream().map(TicketView::from).toList();
    }

    @PostMapping("/tickets/arcade")
    @ResponseStatus(HttpStatus.CREATED)
    public TicketView enqueueArcade(@Valid @RequestBody QueueRequest request) {
        Party party = new Party(new PartyId("party-" + UUID.randomUUID()),
                request.playerIds().stream().map(PlayerId::new).toList());
        return TicketView.from(findMatch.findMatch(party, GameMode.ARCADE, request.region(), request.latencyMs()));
    }

    @PostMapping("/tickets/ranked")
    @ResponseStatus(HttpStatus.CREATED)
    public TicketView enqueueRanked(@Valid @RequestBody QueueRequest request) {
        Party party = new Party(new PartyId("party-" + UUID.randomUUID()),
                request.playerIds().stream().map(PlayerId::new).toList());
        return TicketView.from(findMatch.findMatch(party, GameMode.RANKED, request.region(), request.latencyMs()));
    }

    @GetMapping("/tickets/{id}")
    public TicketView get(@PathVariable String id) {
        return TicketView.from(getTicket.get(new TicketId(id)));
    }

    @DeleteMapping("/tickets/{id}")
    public TicketView cancel(@PathVariable String id) {
        return TicketView.from(cancel.cancel(new TicketId(id)));
    }

    @GetMapping("/reconnect/{playerId}")
    public Partida reconnect(@PathVariable String playerId) {
        return reconnect.reconnect(new PlayerId(playerId))
                .orElseThrow(() -> new NoSuchElementException("No hay partida activa para el jugador: " + playerId));
    }

    @PostMapping("/cycle")
    public List<Partida> cycle() {
        return runCycle.runCycle();
    }

    private boolean hasRole(Authentication authentication, String expectedAuthority) {
        if (authentication == null || authentication.getAuthorities() == null) {
            return false;
        }
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> expectedAuthority.equals(authority.getAuthority()));
    }

    public record FindMatchRequest(@NotEmpty @Size(max = 5) List<@NotBlank String> playerIds,
                                   @NotNull GameMode mode, @NotBlank String region,
                                   @Min(0) int latencyMs) { }

    public record QueueRequest(@NotEmpty @Size(max = 5) List<@NotBlank String> playerIds,
                               @NotBlank String region,
                               @Min(0) int latencyMs) { }

    public record TicketView(String id, String status, Integer rating, String partidaId) {
        static TicketView from(Ticket ticket) {
            return new TicketView(ticket.id().value(), ticket.estado().name(), ticket.rating(),
                    ticket.partidaId() == null ? null : ticket.partidaId().value());
        }
    }
}
