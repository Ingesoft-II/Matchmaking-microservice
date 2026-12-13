package com.killerprotocol.matchmaking.application.service;

import com.killerprotocol.matchmaking.domain.model.PlayerId;
import com.killerprotocol.matchmaking.domain.model.Team;
import com.killerprotocol.matchmaking.domain.model.Ticket;
import com.killerprotocol.matchmaking.domain.policy.RatingPolicy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public class MatchBuilder {

    public record MatchGroup(List<Ticket> tickets, Team teamA, Team teamB) { }

    public Optional<MatchGroup> buildMatch(List<Ticket> candidates, RatingPolicy policy, Instant now) {
        if (policy == null) {
            throw new IllegalStateException("No hay una política registrada para el modo solicitado.");
        }
        List<Ticket> disponibles = new ArrayList<>(candidates);
        while (!disponibles.isEmpty()) {
            Ticket ancla = disponibles.get(0);
            List<Ticket> grupo = new ArrayList<>();
            grupo.add(ancla);
            int jugadores = ancla.party().size();
            for (int i = 1; i < disponibles.size() && jugadores < 10; i++) {
                Ticket candidato = disponibles.get(i);
                if (jugadores + candidato.party().size() > 10) {
                    continue;
                }
                if (!compatible(candidato, grupo, policy, now)) {
                    continue;
                }
                grupo.add(candidato);
                jugadores += candidato.party().size();
            }
            if (jugadores == 10) {
                return repartir(grupo);
            }
            disponibles.remove(ancla);
        }
        return Optional.empty();
    }

    private boolean compatible(Ticket candidate, List<Ticket> grupo, RatingPolicy policy, Instant now) {
        for (Ticket otro : grupo) {
            long waited = Math.max(candidate.waitedSec(now), otro.waitedSec(now));
            if (!policy.canMatch(candidate, otro, waited)) {
                return false;
            }
        }
        return true;
    }

    private Optional<MatchGroup> repartir(List<Ticket> grupo) {
        Set<PlayerId> todos = new HashSet<>();
        for (Ticket ticket : grupo) {
            for (PlayerId jugador : ticket.party().members()) {
                if (!todos.add(jugador)) {
                    return Optional.empty();
                }
            }
        }
        List<Ticket> ordenados = grupo.stream()
                .sorted(Comparator.comparingInt((Ticket t) -> t.party().size()).reversed())
                .toList();
        List<PlayerId> equipoA = new ArrayList<>();
        List<PlayerId> equipoB = new ArrayList<>();
        if (!repartirParties(ordenados, 0, equipoA, equipoB)) {
            return Optional.empty();
        }
        return Optional.of(new MatchGroup(List.copyOf(grupo), new Team(equipoA), new Team(equipoB)));
    }

    private boolean repartirParties(List<Ticket> tickets, int index, List<PlayerId> a, List<PlayerId> b) {
        if (index == tickets.size()) {
            return a.size() == 5 && b.size() == 5;
        }
        List<PlayerId> miembros = tickets.get(index).party().members();
        if (a.size() + miembros.size() <= 5) {
            a.addAll(miembros);
            if (repartirParties(tickets, index + 1, a, b)) {
                return true;
            }
            a.subList(a.size() - miembros.size(), a.size()).clear();
        }
        if (b.size() + miembros.size() <= 5) {
            b.addAll(miembros);
            if (repartirParties(tickets, index + 1, a, b)) {
                return true;
            }
            b.subList(b.size() - miembros.size(), b.size()).clear();
        }
        return false;
    }
}
