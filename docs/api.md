# API REST del microservicio Matchmaking

---

## Resumen

| Método | Ruta | Autenticación | Respuestas |
|---|---|---|---|
| `POST` | `/api/v1/matchmaking/tickets` | `X-Player-Id` | `202`, `400`, `401`, `403`, `409` |
| `GET` | `/api/v1/matchmaking/tickets/{ticketId}` | `X-Player-Id` | `200`, `401`, `403`, `404` |
| `DELETE` | `/api/v1/matchmaking/tickets/{ticketId}` | `X-Player-Id` | `204`, `401`, `403`, `404`, `409` |
| `GET` | `/api/v1/matchmaking/players/me/active-match` | `X-Player-Id` | `200`, `401`, `404` |
| `POST` | `/internal/v1/matchmaking/cycle` | `X-Internal-Token` | `200`, `401` |
| `GET` | `/api/v1/salud` | Pública (sin autenticación) | `200` |

---

## 1. Base URL y versionado

| Elemento | Valor |
|---|---|
| Base URL local | `http://localhost:8082` |
| Prefijo de la API pública | `/api/v1/matchmaking` |
| Prefijo de la API interna | `/internal/v1/matchmaking` |
| Swagger UI | `/swagger-ui.html` |
| Contrato servido | `/openapi.yaml` |
| Documentación generada | `/v3/api-docs/**` |

El puerto por defecto es `8082` y se puede cambiar con la variable de entorno `PORT`.

- Swagger UI: <http://localhost:8082/swagger-ui.html>
- Contrato OpenAPI servido por el propio servicio: <http://localhost:8082/openapi.yaml>

### Versionado

La API está versionada en la propia ruta:

- La API pública usa el prefijo `/api/v1/...` y todo lo relacionado con emparejamiento vive bajo `/api/v1/matchmaking/...`.
- La API interna usa el prefijo `/internal/v1/...` y está reservada para llamadas servicio a servicio dentro de la red.

Cambios incompatibles se introducirán en un nuevo prefijo de versión; las rutas `/api/v1/...` actuales se consideran estables dentro de la versión `1`.

---

## 2. Autenticación y seguridad

El microservicio **no autentica por sí mismo**. La validación del JWT del jugador se realiza en el API Gateway, que inyecta la identidad del solicitante en una cabecera. El servicio confía en esa identidad y aplica reglas de autorización sobre ella.

### 2.1 `X-Player-Id` (identidad del jugador)

- Cabecera obligatoria en **todas las rutas salvo las públicas**.
- Contiene el identificador del jugador autenticado por el API Gateway.
- El servicio la usa para construir la identidad del solicitante (`Authentication#getName()`).
- Si falta o está vacía en una ruta protegida, la respuesta es `401` con cuerpo `application/problem+json`.

Ejemplo de cuerpo `401` cuando falta la identidad:

```json
{
  "type": "https://killerprotocol.dev/problems/identidad-requerida",
  "title": "Identidad requerida",
  "status": 401,
  "detail": "La solicitud no incluye la cabecera X-Player-Id; debe ir autenticada a través del API Gateway."
}
```

### 2.2 `X-Internal-Token` (llamadas internas)

- Obligatorio en todas las rutas bajo `/internal/**`.
- Debe coincidir con el valor configurado en la variable de entorno `INTERNAL_TOKEN`.
- Si falta o no coincide, la respuesta es `401` con cuerpo `application/problem+json`:

```json
{
  "type": "https://killerprotocol.dev/problems/token-interno-requerido",
  "title": "Token interno requerido",
  "status": 401,
  "detail": "La solicitud interna no incluye la cabecera X-Internal-Token válida."
}
```

Las rutas internas **no se enrutan a través del API Gateway**: están pensadas para llamadas directas dentro de la red interna (por ejemplo, orquestación o pruebas operativas).

### 2.3 `X-Request-Id` (correlación)

- Cabecera **opcional**.
- Si se envía y cumple el patrón `[A-Za-z0-9-]{1,64}`, se reutiliza tal cual.
- Si falta o no cumple el patrón, el servicio genera un identificador aleatorio.
- El valor final siempre se devuelve en la cabecera de respuesta `X-Request-Id`.
- El mismo valor se propaga al MDC de los logs, de modo que todas las líneas de log de una solicitud incluyen el `requestId`.
- Cuando existe, también aparece en el campo `traceId` de las respuestas de error `application/problem+json`.

### 2.4 Rutas públicas

Las siguientes rutas no requieren autenticación:

- `/api/v1/salud`
- `/swagger-ui/**`
- `/v3/api-docs/**`
- `/openapi.yaml`
- `/actuator/**`
- `/internal/**` (protegidas además por `X-Internal-Token`)

Todas las demás rutas exigen identidad de jugador.

---

## 3. Endpoints

### 3.1 `POST /api/v1/matchmaking/tickets`

Encola un grupo de jugadores para buscar partida.

**Cabeceras**

| Cabecera | Obligatoria | Descripción |
|---|---|---|
| `X-Player-Id` | Sí | Identificador del jugador solicitante. |
| `Content-Type` | Sí | `application/json`. |
| `X-Request-Id` | No | Correlación de la solicitud. |

**Cuerpo de ejemplo**

```json
{
  "members": ["p-1", "p-2"],
  "mode": "RANKED",
  "region": "sa-east",
  "latencyMs": 38
}
```

**Respuestas**

- `202 Accepted` — Ticket aceptado y en estado `WAITING`.

  ```json
  {
    "ticketId": "3f1a1c1e-2b2a-4a9c-9d1e-8f7b6c5d4e3f",
    "state": "WAITING",
    "mode": "RANKED",
    "region": "sa-east",
    "createdAt": "2026-12-11T22:10:00Z",
    "partidaId": null,
    "server": null
  }
  ```

- `400 Bad Request` — Datos de entrada inválidos (ver [Errores](#5-errores-rfc-7807)).
- `401 Unauthorized` — Falta la identidad del jugador.
- `403 Forbidden` — El solicitante no pertenece a la lista `members`.
- `409 Conflict` — Algún jugador ya está en cola o en una partida activa.

**Caso de uso:** un cliente encola a un grupo de 1 a 5 jugadores y recibe el ticket para poder hacer seguimiento del emparejamiento.

---

### 3.2 `GET /api/v1/matchmaking/tickets/{ticketId}`

Consulta el estado actual de un ticket.

**Parámetros de ruta**

| Parámetro | Tipo | Descripción |
|---|---|---|
| `ticketId` | `string` | Identificador del ticket. |

**Cabeceras**

| Cabecera | Obligatoria | Descripción |
|---|---|---|
| `X-Player-Id` | Sí | Identificador del jugador solicitante. |
| `X-Request-Id` | No | Correlación de la solicitud. |

**Respuestas**

- `200 OK` — Estado actual del ticket. Si está `MATCHED`, incluye `partidaId` y los datos del `server` cuando la partida ya tiene servidor asignado.

  ```json
  {
    "ticketId": "3f1a1c1e-2b2a-4a9c-9d1e-8f7b6c5d4e3f",
    "state": "MATCHED",
    "mode": "RANKED",
    "region": "sa-east",
    "createdAt": "2026-12-11T22:10:00Z",
    "partidaId": "7c2b9d1e-4a5f-4b3c-8d2e-1a6f5e4d3c2b",
    "server": {
      "host": "10.0.3.12",
      "port": 27015,
      "token": "gs-token"
    }
  }
  ```

- `401 Unauthorized` — Falta la identidad del jugador.
- `403 Forbidden` — El solicitante no pertenece al grupo del ticket.
- `404 Not Found` — No existe el ticket.

**Caso de uso:** el frontend sondea el ticket hasta pasar a `MATCHED` y obtiene los datos del servidor donde debe conectar el cliente de juego.

---

### 3.3 `DELETE /api/v1/matchmaking/tickets/{ticketId}`

Cancela un ticket. Solo es posible cancelar tickets en estado `WAITING`.

**Parámetros de ruta**

| Parámetro | Tipo | Descripción |
|---|---|---|
| `ticketId` | `string` | Identificador del ticket. |

**Cabeceras**

| Cabecera | Obligatoria | Descripción |
|---|---|---|
| `X-Player-Id` | Sí | Identificador del jugador solicitante. |
| `X-Request-Id` | No | Correlación de la solicitud. |

**Respuestas**

- `204 No Content` — Ticket cancelado correctamente. La respuesta no incluye cuerpo.
- `401 Unauthorized` — Falta la identidad del jugador.
- `403 Forbidden` — El solicitante no pertenece al grupo del ticket.
- `404 Not Found` — No existe el ticket.
- `409 Conflict` — El ticket no está en estado `WAITING` (por ejemplo, ya está `MATCHED`, `CANCELLED` o `EXPIRED`).

**Caso de uso:** el jugador abandona la cola antes de ser emparejado; el servicio libera al grupo y notifica la cancelación a los suscriptores de eventos.

---

### 3.4 `GET /api/v1/matchmaking/players/me/active-match`

Devuelve la partida activa del jugador identificado por `X-Player-Id`. Útil para reconectar a una partida en curso.

**Cabeceras**

| Cabecera | Obligatoria | Descripción |
|---|---|---|
| `X-Player-Id` | Sí | Identificador del jugador solicitante. |
| `X-Request-Id` | No | Correlación de la solicitud. |

**Respuestas**

- `200 OK` — Partida activa encontrada.

  ```json
  {
    "partidaId": "7c2b9d1e-4a5f-4b3c-8d2e-1a6f5e4d3c2b",
    "mode": "RANKED",
    "map": "Bunker",
    "region": "sa-east",
    "server": {
      "host": "10.0.3.12",
      "port": 27015,
      "token": "gs-token"
    },
    "teamA": [
      { "playerId": "p-1", "rating": 1510 },
      { "playerId": "p-2", "rating": 1498 },
      { "playerId": "p-3", "rating": 1505 },
      { "playerId": "p-4", "rating": 1489 },
      { "playerId": "p-5", "rating": 1522 }
    ],
    "teamB": [
      { "playerId": "p-6", "rating": 1502 },
      { "playerId": "p-7", "rating": 1518 },
      { "playerId": "p-8", "rating": 1495 },
      { "playerId": "p-9", "rating": 1509 },
      { "playerId": "p-10", "rating": 1500 }
    ]
  }
  ```

- `401 Unauthorized` — Falta la identidad del jugador.
- `404 Not Found` — El jugador no tiene partida activa.

**Caso de uso:** al reiniciar la aplicación o perder la conexión, el cliente consulta esta ruta para recuperar servidor, equipos y ratings de la partida en la que estaba.

---

### 3.5 `POST /internal/v1/matchmaking/cycle`

Ejecuta manualmente un ciclo de emparejamiento. Ruta interna, no enrutada por el API Gateway.

> El ciclo también se ejecuta automáticamente de forma periódica; esta ruta permite forzarlo bajo demanda.

**Cabeceras**

| Cabecera | Obligatoria | Descripción |
|---|---|---|
| `X-Internal-Token` | Sí | Secreto compartido con el resto de servicios internos. |
| `X-Request-Id` | No | Correlación de la solicitud. |

**Respuestas**

- `200 OK` — Lista de partidas formadas en el ciclo. La lista puede estar vacía si no hubo emparejamientos posibles.

  ```json
  [
    {
      "partidaId": "7c2b9d1e-4a5f-4b3c-8d2e-1a6f5e4d3c2b",
      "mode": "RANKED",
      "map": "Bunker",
      "region": "sa-east",
      "serverAddress": "memory://sa-east/ranked/7c2b9d1e-4a5f-4b3c-8d2e-1a6f5e4d3c2b",
      "teamA": ["p-1", "p-2", "p-3", "p-4", "p-5"],
      "teamB": ["p-6", "p-7", "p-8", "p-9", "p-10"],
      "createdAt": "2026-12-11T22:10:00Z"
    }
  ]
  ```

- `401 Unauthorized` — Falta o es incorrecto el token interno.

**Caso de uso:** herramienta operativa o prueba manual para comprobar el emparejamiento sin esperar al scheduler.

---

### 3.6 `GET /api/v1/salud`

Verificación de servicio sin autenticación, pensada para contenedores y orquestadores.

**Cabeceras**

| Cabecera | Obligatoria | Descripción |
|---|---|---|
| `X-Request-Id` | No | Correlación de la solicitud. |

**Respuestas**

- `200 OK` — Servicio activo.

  ```json
  {
    "status": "UP",
    "timestamp": "2026-12-11T22:10:00Z"
  }
  ```

**Caso de uso:** liveness/readiness de Docker, Kubernetes u otros orquestadores.

---

## 4. Esquemas

### 4.1 `CreateTicketRequest`

Cuerpo de entrada para encolar un grupo.

| Campo | Tipo | Obligatorio | Reglas |
|---|---|---|---|
| `members` | `array<string>` | Sí | Entre 1 y 5 elementos; cada identificador no puede estar vacío. |
| `mode` | `string` (`GameMode`) | Sí | Valores permitidos: `RANKED`, `ARCADE`. |
| `region` | `string` | Sí | Valores permitidos: `sa-east`, `na-east`, `eu-west`. |
| `latencyMs` | `integer` | Sí | Mayor o igual que `0`. |

Ejemplo:

```json
{
  "members": ["p-1", "p-2"],
  "mode": "RANKED",
  "region": "sa-east",
  "latencyMs": 38
}
```

### 4.2 `GameMode`

Modo de juego admitido por el servicio.

| Valor | Descripción |
|---|---|
| `RANKED` | Partida clasificatoria orientada a rating. |
| `ARCADE` | Partida rápida con reglas de latencia más laxas. |

### 4.3 `TicketResponse`

Estado de un ticket de emparejamiento.

| Campo | Tipo | Nullable | Descripción |
|---|---|---|---|
| `ticketId` | `string` | No | Identificador del ticket. |
| `state` | `string` | No | Estado del ticket (ver tabla de abajo). |
| `mode` | `string` (`GameMode`) | No | Modo de juego del ticket. |
| `region` | `string` | No | Región solicitada. |
| `createdAt` | `string` (date-time) | No | Instante de creación en formato ISO-8601 UTC. |
| `partidaId` | `string` | Sí | Identificador de la partida asignada. `null` mientras el ticket no está emparejado. |
| `server` | [`ServerResponse`](#46-serverresponse) | Sí | Datos del servidor. `null` si la partida aún no tiene servidor. |

**Estados del ticket**

| Estado | Significado |
|---|---|
| `WAITING` | El ticket está en cola esperando emparejamiento. |
| `MATCHED` | El ticket fue emparejado y tiene partida asignada. |
| `CANCELLED` | El ticket fue cancelado por el solicitante. |
| `EXPIRED` | El ticket expiró por espera máxima. |

Ejemplo:

```json
{
  "ticketId": "3f1a1c1e-2b2a-4a9c-9d1e-8f7b6c5d4e3f",
  "state": "WAITING",
  "mode": "RANKED",
  "region": "sa-east",
  "createdAt": "2026-12-11T22:10:00Z",
  "partidaId": null,
  "server": null
}
```

### 4.4 `PartidaResponse`

Partida activa del solicitante, usada para reconexión.

| Campo | Tipo | Obligatorio | Descripción |
|---|---|---|---|
| `partidaId` | `string` | Sí | Identificador de la partida. |
| `mode` | `string` (`GameMode`) | Sí | Modo de juego. |
| `map` | `string` | Sí | Mapa asignado. |
| `region` | `string` | Sí | Región de la partida. |
| `server` | [`ServerResponse`](#46-serverresponse) | No | Datos del servidor de juego. |
| `teamA` | `array<PlayerRatingResponse>` | Sí | Equipo A con `playerId` y `rating`. |
| `teamB` | `array<PlayerRatingResponse>` | Sí | Equipo B con `playerId` y `rating`. |

### 4.5 `PartidaCreadaResponse`

Partida resultado de un ciclo de emparejamiento (respuesta del endpoint interno).

| Campo | Tipo | Obligatorio | Descripción |
|---|---|---|---|
| `partidaId` | `string` | Sí | Identificador de la partida creada. |
| `mode` | `string` (`GameMode`) | Sí | Modo de juego. |
| `map` | `string` | Sí | Mapa asignado. |
| `region` | `string` | Sí | Región de la partida. |
| `serverAddress` | `string` | Sí | Dirección o referencia del servidor asignado. |
| `teamA` | `array<string>` | Sí | Identificadores de jugadores del equipo A. |
| `teamB` | `array<string>` | Sí | Identificadores de jugadores del equipo B. |
| `createdAt` | `string` (date-time) | Sí | Instante de creación de la partida. |

Ejemplo:

```json
{
  "partidaId": "7c2b9d1e-4a5f-4b3c-8d2e-1a6f5e4d3c2b",
  "mode": "RANKED",
  "map": "Bunker",
  "region": "sa-east",
  "serverAddress": "memory://sa-east/ranked/7c2b9d1e-4a5f-4b3c-8d2e-1a6f5e4d3c2b",
  "teamA": ["p-1", "p-2", "p-3", "p-4", "p-5"],
  "teamB": ["p-6", "p-7", "p-8", "p-9", "p-10"],
  "createdAt": "2026-12-11T22:10:00Z"
}
```

### 4.6 `ServerResponse`

Datos de conexión al servidor de juego.

| Campo | Tipo | Obligatorio | Descripción |
|---|---|---|---|
| `host` | `string` | Sí | Host o dirección del servidor. |
| `port` | `integer` | Sí | Puerto del servidor. |
| `token` | `string` | Sí | Token de acceso a la sesión de juego. |

Ejemplo:

```json
{
  "host": "10.0.3.12",
  "port": 27015,
  "token": "gs-token"
}
```

### 4.7 `PlayerRatingResponse`

Jugador con su rating dentro de una partida.

| Campo | Tipo | Obligatorio | Nullable | Descripción |
|---|---|---|---|---|
| `playerId` | `string` | Sí | No | Identificador del jugador. |
| `rating` | `integer` | No | Sí | Rating del jugador en el momento del emparejamiento. |

Ejemplo:

```json
{
  "playerId": "p-1",
  "rating": 1510
}
```

### 4.8 `SaludView`

Respuesta del endpoint de salud.

| Campo | Tipo | Obligatorio | Descripción |
|---|---|---|---|
| `status` | `string` | Sí | Estado del servicio (por ejemplo, `UP`). |
| `timestamp` | `string` (date-time) | Sí | Instante de la verificación en formato ISO-8601 UTC. |

---

## 5. Errores (RFC 7807)

Todas las respuestas de error de la API siguen el formato **RFC 7807** (`application/problem+json`) y son generadas por el manejador global de excepciones del servicio.

### 5.1 Campos del problema

| Campo | Tipo | Presente siempre | Descripción |
|---|---|---|---|
| `type` | `string` (URI) | Sí | Identificador del tipo de problema, bajo el prefijo `https://killerprotocol.dev/problems/`. |
| `title` | `string` | Sí | Título legible del error. |
| `status` | `integer` | Sí | Código HTTP de la respuesta. |
| `detail` | `string` | Sí | Descripción concreta del error. |
| `instance` | `string` (URI) | Sí | Ruta de la solicitud que originó el error. |
| `traceId` | `string` | No | Correlación con el `requestId` de la solicitud (presente cuando existe `X-Request-Id` o el generado). |
| `errors` | `array` | No | **Solo** en `400` de validación de campos. Cada elemento tiene `field` y `message`. |

Ejemplo de `400` con errores de validación:

```json
{
  "type": "https://killerprotocol.dev/problems/validacion",
  "title": "Datos de entrada inválidos",
  "status": 400,
  "detail": "Uno o más campos no superan la validación.",
  "instance": "/api/v1/matchmaking/tickets",
  "traceId": "req-123",
  "errors": [
    {
      "field": "region",
      "message": "debe ser una de: sa-east, na-east, eu-west"
    }
  ]
}
```

### 5.2 Tabla de errores

| `type` | Código HTTP | Excepción | Cuándo ocurre |
|---|---|---|---|
| `https://killerprotocol.dev/problems/ticket-no-encontrado` | `404` | `TicketNoEncontradoException` | El `ticketId` de la ruta no existe en el almacén. |
| `https://killerprotocol.dev/problems/partida-no-activa` | `404` | `PartidaNoActivaException` | El jugador consultado no tiene partida activa en `GET /players/me/active-match`. |
| `https://killerprotocol.dev/problems/recurso-no-encontrado` | `404` | `NoSuchElementException` | No se encontró un recurso requerido por la operación. |
| `https://killerprotocol.dev/problems/acceso-denegado` | `403` | `AccesoDenegadoException` | El solicitante no pertenece al grupo del ticket o no está autorizado sobre el recurso. |
| `https://killerprotocol.dev/problems/conflicto-de-estado` | `409` | `TransicionInvalidaException`, `TicketConflictException`, `JugadorOcupadoException` | Transición de estado inválida (por ejemplo, cancelar un ticket `MATCHED`) o jugador ya en cola/partida activa. |
| `https://killerprotocol.dev/problems/solicitud-invalida` | `400` | `IllegalArgumentException` | Regla de negocio incumplida en la solicitud (por ejemplo, datos inconsistentes). |
| `https://killerprotocol.dev/problems/validacion` | `400` | `MethodArgumentNotValidException` | Uno o más campos del cuerpo no pasan la validación declarada. Incluye `errors[]`. |
| `https://killerprotocol.dev/problems/cuerpo-invalido` | `400` | `HttpMessageNotReadableException` | El cuerpo JSON es ilegible, está mal formado o no coincide con el esquema esperado. |
| `https://killerprotocol.dev/problems/media-type-no-soportado` | `415` | `HttpMediaTypeNotSupportedException` | La solicitud no se envía como `application/json`. |
| `https://killerprotocol.dev/problems/error-interno` | `500` | `Exception` (no controlada) | Error inesperado del servidor. El detalle se registra en los logs. |
| `https://killerprotocol.dev/problems/identidad-requerida` | `401` | Punto de entrada de seguridad | Falta la cabecera `X-Player-Id` en una ruta protegida. |
| `https://killerprotocol.dev/problems/token-interno-requerido` | `401` | Filtro de token interno | Falta o no coincide `X-Internal-Token` en una ruta `/internal/**`. |

> El campo `traceId` se incluye en los problemas generados por el manejador global cuando hay `requestId` disponible en el MDC. Los problemas `401` emitidos directamente por los filtros de identidad y token interno pueden incluir únicamente `type`, `title`, `status` y `detail`.

---

## 6. Ejemplos con `curl`

> Sustituye `localhost:8082` por la base URL real del entorno y `INTERNAL_TOKEN` por el valor configurado.

### 6.1 Encolar un grupo de jugadores

```bash
curl -X POST "http://localhost:8082/api/v1/matchmaking/tickets" \
  -H "Content-Type: application/json" \
  -H "X-Player-Id: p-1" \
  -H "X-Request-Id: req-123" \
  -d '{
    "members": ["p-1", "p-2"],
    "mode": "RANKED",
    "region": "sa-east",
    "latencyMs": 38
  }'
```

### 6.2 Consultar un ticket

```bash
curl -X GET "http://localhost:8082/api/v1/matchmaking/tickets/3f1a1c1e-2b2a-4a9c-9d1e-8f7b6c5d4e3f" \
  -H "X-Player-Id: p-1"
```

### 6.3 Cancelar un ticket

```bash
curl -X DELETE "http://localhost:8082/api/v1/matchmaking/tickets/3f1a1c1e-2b2a-4a9c-9d1e-8f7b6c5d4e3f" \
  -H "X-Player-Id: p-1"
```

### 6.4 Consultar la partida activa del jugador

```bash
curl -X GET "http://localhost:8082/api/v1/matchmaking/players/me/active-match" \
  -H "X-Player-Id: p-1"
```

### 6.5 Ejecutar un ciclo de emparejamiento interno

```bash
curl -X POST "http://localhost:8082/internal/v1/matchmaking/cycle" \
  -H "X-Internal-Token: INTERNAL_TOKEN"
```

### 6.6 Verificar la salud del servicio

```bash
curl -X GET "http://localhost:8082/api/v1/salud"
```

---

## 7. Límites de negocio

| Regla | Comportamiento |
|---|---|
| Tamaño del grupo | Entre **1 y 5** jugadores. Fuera de ese rango, la solicitud se rechaza con `400`. |
| Solicitante | Debe aparecer en la lista `members` del ticket. Si no, la respuesta es `403`. |
| Regiones válidas | `sa-east`, `na-east`, `eu-west`. Cualquier otro valor produce `400`. |
| Latencia | `latencyMs` debe ser mayor o igual que `0`; un valor negativo produce `400`. |
| Modos de juego | Solo `RANKED` y `ARCADE`; cualquier otro valor produce `400`. |
| Jugador ocupado | Si algún miembro ya tiene ticket en cola o partida activa, la respuesta es `409`. |
| Cancelación | Solo se pueden cancelar tickets en estado `WAITING`; cancelar uno `MATCHED`, `CANCELLED` o `EXPIRED` produce `409`. |

---

## Enlaces relacionados

- Contrato OpenAPI: [`openapi.yaml`](../openapi.yaml)
- Controladores HTTP: `src/main/java/com/killerprotocol/matchmaking/adapter/in/web/`
- Configuración de seguridad: `src/main/java/com/killerprotocol/matchmaking/config/SecurityConfig.java`
