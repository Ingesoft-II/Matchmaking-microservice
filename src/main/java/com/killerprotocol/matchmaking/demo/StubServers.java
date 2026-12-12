package com.killerprotocol.matchmaking.demo;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class StubServers {

    private static final Logger log = LoggerFactory.getLogger(StubServers.class);

    public static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";

    public enum Status { OK, NOT_FOUND, SERVER_UNAVAILABLE }

    private final Map<String, Status> progresoStatus = new ConcurrentHashMap<>();
    private final Map<String, Status> orquestadorStatus = new ConcurrentHashMap<>();
    private final Map<String, Integer> reservasActivas = new ConcurrentHashMap<>();
    private final AtomicInteger solicitudesProgress = new AtomicInteger();
    private final AtomicInteger solicitudesOrquestador = new AtomicInteger();
    private final AtomicInteger servidorContador = new AtomicInteger();

    private HttpServer progreso;
    private HttpServer orquestador;

    public StubServers() {
        this(0, 0);
    }

    public StubServers(int progresoPort, int orquestadorPort) {
        try {
            this.progreso = HttpServer.create(new InetSocketAddress(progresoPort), 0);
            this.orquestador = HttpServer.create(new InetSocketAddress(orquestadorPort), 0);
        } catch (IOException e) {
            throw new IllegalStateException("No se pudieron crear los servidores stub", e);
        }
        this.progreso.setExecutor(Executors.newFixedThreadPool(4));
        this.orquestador.setExecutor(Executors.newFixedThreadPool(4));

        progreso.createContext("/api/v1/players/", this::manejarRating);
        orquestador.createContext("/api/v1/servers/allocate", this::manejarAllocate);
        orquestador.createContext("/api/v1/servers/", this::manejarReservation);
    }

    public void start() {
        progreso.start();
        orquestador.start();
        log.info("StubServers: Progreso en http://localhost:{} y Orquestador en http://localhost:{}",
                progreso.getAddress().getPort(), orquestador.getAddress().getPort());
    }

    public void stop() {
        progreso.stop(0);
        orquestador.stop(0);
    }

    public int progresoPort() {
        return progreso.getAddress().getPort();
    }

    public int orquestadorPort() {
        return orquestador.getAddress().getPort();
    }

    public String progresoUrl() {
        return "http://localhost:" + progresoPort();
    }

    public String orquestadorUrl() {
        return "http://localhost:" + orquestadorPort();
    }

    public void setProgresoStatus(Status status) {
        progresoStatus.put("global", status);
    }

    public void setOrquestadorStatus(Status status) {
        orquestadorStatus.put("global", status);
    }

    public int reservasActivas() {
        return reservasActivas.size();
    }

    public int solicitudesProgreso() {
        return solicitudesProgress.get();
    }

    public int solicitudesOrquestador() {
        return solicitudesOrquestador.get();
    }

    public void reiniciarContadores() {
        solicitudesProgress.set(0);
        solicitudesOrquestador.set(0);
    }

    public void limpiarReservas() {
        reservasActivas.clear();
    }

    // ------------------------------------------------------------------ handlers

    private void manejarRating(HttpExchange exchange) throws IOException {
        solicitudesProgress.incrementAndGet();
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            responderJson(exchange, 405, "{\"error\":\"method-not-allowed\"}");
            return;
        }
        String path = exchange.getRequestURI().getPath();
        String playerId = path.substring("/api/v1/players/".length());
        int corte = playerId.lastIndexOf("/rating");
        if (corte > 0) {
            playerId = playerId.substring(0, corte);
        }
        playerId = playerId.replace("/", "").trim();
        if (playerId.startsWith("desconocido-")) {
            responderJson(exchange, 404, "{\"error\":\"jugador-desconocido\"}");
            return;
        }
        if (playerId.startsWith("caidos-")) {
            responderJson(exchange, 503, "{\"error\":\"servicio-no-disponible\"}");
            return;
        }
        if (playerId.isBlank()) {
            responderJson(exchange, 400, "{\"error\":\"playerId-requerido\"}");
            return;
        }

        Status status = progresoStatus.getOrDefault("global:" + playerId, progresoStatus.get("global"));
        if (status == null && playerId.startsWith("desconocido-")) {
            status = Status.NOT_FOUND;
        }
        if (status == null && playerId.startsWith("caidos-")) {
            status = Status.SERVER_UNAVAILABLE;
        }
        if (status == null) {
            status = Status.OK;
        }

        switch (status) {
            case NOT_FOUND -> responderJson(exchange, 404, "{\"error\":\"jugador-desconocido\"}");
            case SERVER_UNAVAILABLE -> responderJson(exchange, 503, "{\"error\":\"servicio-no-disponible\"}");
            default -> responderJson(exchange, 200,
                    "{\"playerId\":\"" + playerId + "\",\"rating\":" + ratingPara(playerId) + "}");
        }
    }

    private void manejarAllocate(HttpExchange exchange) throws IOException {
        solicitudesOrquestador.incrementAndGet();
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            responderJson(exchange, 405, "{\"error\":\"method-not-allowed\"}");
            return;
        }
        Status status = orquestadorStatus.get("global");
        if (status == Status.SERVER_UNAVAILABLE) {
            responderJson(exchange, 503, "{\"error\":\"sin-servidores\"}");
            return;
        }

        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String region = extraerCampo(body, "region");
        if (region == null || region.isBlank()) {
            responderJson(exchange, 400, "{\"error\":\"region-requerida\"}");
            return;
        }

        int n = servidorContador.incrementAndGet();
        String serverId = "gs-" + n;
        String host = "10.0.3." + n;
        int port = 27015;
        String token = "token-demo-" + n;
        reservasActivas.put(serverId, n);
        responderJson(exchange, 200,
                "{\"serverId\":\"" + serverId + "\",\"host\":\"" + host + "\",\"port\":" + port
                        + ",\"token\":\"" + token + "\"}");
    }

    private void manejarReservation(HttpExchange exchange) throws IOException {
        if (!"DELETE".equalsIgnoreCase(exchange.getRequestMethod())) {
            responderJson(exchange, 405, "{\"error\":\"method-not-allowed\"}");
            return;
        }
        String path = exchange.getRequestURI().getPath();
        String resto = path.substring("/api/v1/servers/".length());
        String serverId = resto.substring(0, resto.lastIndexOf("/reservation"));
        reservasActivas.remove(serverId);
        exchange.sendResponseHeaders(204, -1);
        exchange.close();
    }

    // ------------------------------------------------------------------ utilidades

    /** Rating determinista por jugador: 1000 + (hash % 500), para partidas RANKED variadas. */
    private int ratingPara(String playerId) {
        return 1000 + Math.abs(playerId.hashCode() % 500);
    }

    private String extraerCampo(String json, String campo) {
        String clave = "\"" + campo + "\"";
        int inicio = json.indexOf(clave);
        if (inicio < 0) {
            return null;
        }
        int dosPuntos = json.indexOf(':', inicio + clave.length());
        if (dosPuntos < 0) {
            return null;
        }
        int coma = json.indexOf(',', dosPuntos);
        int llave = json.indexOf('}', dosPuntos);
        int fin = coma > 0 ? coma : (llave > 0 ? llave : json.length());
        String valor = json.substring(dosPuntos + 1, fin).trim();
        if (valor.startsWith("\"") && valor.endsWith("\"") && valor.length() >= 2) {
            valor = valor.substring(1, valor.length() - 1);
        }
        return valor;
    }

    private void responderJson(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}