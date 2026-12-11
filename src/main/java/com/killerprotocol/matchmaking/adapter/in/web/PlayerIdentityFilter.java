package com.killerprotocol.matchmaking.adapter.in.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class PlayerIdentityFilter extends OncePerRequestFilter {

    public static final String PLAYER_ID_HEADER = "X-Player-Id";

    private static final String ROLE_PLAYER = "PLAYER";
    private static final String PROBLEM_TYPE = "https://killerprotocol.dev/problems/identidad-requerida";
    private static final List<String> PUBLIC_PREFIXES = List.of(
            "/api/v1/salud",
            "/swagger-ui",
            "/v3/api-docs",
            "/openapi.yaml",
            "/actuator",
            "/internal/"
    );

    private static final Logger log = LoggerFactory.getLogger(PlayerIdentityFilter.class);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (isPublicPath(request.getRequestURI())) {
            filterChain.doFilter(request, response);
            return;
        }

        String playerId = request.getHeader(PLAYER_ID_HEADER);
        if (playerId == null || playerId.isBlank()) {
            writeUnauthorized(request, response);
            return;
        }

        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(
                        playerId.trim(),
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_" + ROLE_PLAYER))
                ));

        filterChain.doFilter(request, response);
    }

    private boolean isPublicPath(String uri) {
        if (uri == null) {
            return false;
        }
        return PUBLIC_PREFIXES.stream().anyMatch(uri::startsWith);
    }

    private void writeUnauthorized(HttpServletRequest request, HttpServletResponse response) throws IOException {
        log.warn("Solicitud sin identidad: método={} uri={}", request.getMethod(), request.getRequestURI());
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter().write("""
                {"type":"%s","title":"Identidad requerida","status":401,"detail":"La solicitud no incluye la cabecera %s; debe ir autenticada a través del API Gateway."}
                """.formatted(PROBLEM_TYPE, PLAYER_ID_HEADER));
    }
}