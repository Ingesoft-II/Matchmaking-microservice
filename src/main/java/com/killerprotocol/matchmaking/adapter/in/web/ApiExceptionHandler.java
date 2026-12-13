package com.killerprotocol.matchmaking.adapter.in.web;

import com.killerprotocol.matchmaking.adapter.in.web.dto.ProblemError;
import com.killerprotocol.matchmaking.domain.exception.AccesoDenegadoException;
import com.killerprotocol.matchmaking.domain.exception.JugadorOcupadoException;
import com.killerprotocol.matchmaking.domain.exception.PartidaNoActivaException;
import com.killerprotocol.matchmaking.domain.exception.TicketConflictException;
import com.killerprotocol.matchmaking.domain.exception.TicketNoEncontradoException;
import com.killerprotocol.matchmaking.domain.exception.TransicionInvalidaException;
import java.net.URI;
import java.util.List;
import java.util.NoSuchElementException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;

@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    private static final String BASE_TYPE = "https://killerprotocol.dev/problems/";

    @ExceptionHandler(TicketNoEncontradoException.class)
    public ProblemDetail ticketNoEncontrado(TicketNoEncontradoException exception, WebRequest request) {
        return problem(HttpStatus.NOT_FOUND, "ticket-no-encontrado", "Ticket no encontrado",
                exception.getMessage(), request);
    }

    @ExceptionHandler(PartidaNoActivaException.class)
    public ProblemDetail partidaNoActiva(PartidaNoActivaException exception, WebRequest request) {
        return problem(HttpStatus.NOT_FOUND, "partida-no-activa", "Partida no activa",
                exception.getMessage(), request);
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ProblemDetail noEncontrado(NoSuchElementException exception, WebRequest request) {
        return problem(HttpStatus.NOT_FOUND, "recurso-no-encontrado", "Recurso no encontrado",
                exception.getMessage(), request);
    }

    @ExceptionHandler(AccesoDenegadoException.class)
    public ProblemDetail accesoDenegado(AccesoDenegadoException exception, WebRequest request) {
        return problem(HttpStatus.FORBIDDEN, "acceso-denegado", "Acceso denegado",
                exception.getMessage(), request);
    }

    @ExceptionHandler({TransicionInvalidaException.class, TicketConflictException.class,
            JugadorOcupadoException.class})
    public ProblemDetail conflicto(RuntimeException exception, WebRequest request) {
        return problem(HttpStatus.CONFLICT, "conflicto-de-estado", "Conflicto de estado",
                exception.getMessage(), request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail badRequest(IllegalArgumentException exception, WebRequest request) {
        return problem(HttpStatus.BAD_REQUEST, "solicitud-invalida", "Solicitud inválida",
                exception.getMessage(), request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail validationError(MethodArgumentNotValidException exception, WebRequest request) {
        ProblemDetail detail = problem(HttpStatus.BAD_REQUEST, "validacion", "Datos de entrada inválidos",
                "Uno o más campos no superan la validación.", request);
        List<ProblemError> errors = exception.getBindingResult().getFieldErrors().stream()
                .map(this::toProblemError)
                .toList();
        detail.setProperty("errors", errors);
        return detail;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail unreadableMessage(HttpMessageNotReadableException exception, WebRequest request) {
        return problem(HttpStatus.BAD_REQUEST, "cuerpo-invalido", "Cuerpo de la solicitud inválido",
                "El cuerpo de la solicitud es inválido o tiene un formato incorrecto.", request);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ProblemDetail unsupportedMediaType(HttpMediaTypeNotSupportedException exception, WebRequest request) {
        return problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "media-type-no-soportado", "Tipo de medio no soportado",
                "El cuerpo debe enviarse como application/json.", request);
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail internalError(Exception exception, WebRequest request) {
        log.error("Error no controlado en la API de matchmaking", exception);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "error-interno", "Error interno del servidor",
                "Ha ocurrido un error inesperado. Intente de nuevo más tarde.", request);
    }

    private ProblemDetail problem(HttpStatus status, String typeSlug, String title, String detail,
                                  WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setType(URI.create(BASE_TYPE + typeSlug));
        problem.setInstance(URI.create(request.getDescription(false).replaceFirst("^uri=", "")));
        problem.setProperty("traceId", traceId());
        return problem;
    }

    private ProblemError toProblemError(FieldError error) {
        return new ProblemError(error.getField(), error.getDefaultMessage());
    }

    private String traceId() {
        String traceId = MDC.get(RequestIdFilter.REQUEST_ID_MDC_KEY);
        return traceId == null ? null : traceId;
    }
}
