package com.killerprotocol.matchmaking.adapter.in.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class InternalTokenFilter extends OncePerRequestFilter {

    public static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";

    private static final String PROBLEM_TYPE = "https://killerprotocol.dev/problems/token-interno-requerido";
    private static final Logger log = LoggerFactory.getLogger(InternalTokenFilter.class);

    private final String expectedToken;

    public InternalTokenFilter(@Value("${matchmaking.internal-token:}") String expectedToken) {
        this.expectedToken = expectedToken;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (!isInternalPath(request.getRequestURI())) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = request.getHeader(INTERNAL_TOKEN_HEADER);
        if (token == null || token.isBlank() || !token.equals(expectedToken)) {
            log.warn("Solicitud interna sin token válido: método={} uri={}", request.getMethod(),
                    request.getRequestURI());
            writeUnauthorized(response);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private boolean isInternalPath(String uri) {
        return uri != null && uri.startsWith("/internal/");
    }

    private void writeUnauthorized(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter().write("""
                {"type":"%s","title":"Token interno requerido","status":401,"detail":"La solicitud interna no incluye la cabecera %s válida."}
                """.formatted(PROBLEM_TYPE, INTERNAL_TOKEN_HEADER));
    }
}