# Flujos de negocio del microservicio Matchmaking

**Objetivo:** Documentar los flujos de negocio end-to-end del microservicio **Matchmaking** (Java 21 / Spring Boot 3.5, arquitectura hexagonal): desde el alta de un ticket de búsqueda hasta el cierre de la partida, incluyendo el ciclo de emparejamiento, la máquina de estados del ticket, la topología de eventos y la persistencia en Redis.

**Público:** Desarrolladores y QA.

**Fuente de verdad:** Las clases fuente listadas en cada sección. Todo diagrama refleja el orden real de ejecución del código; si el código cambia, este documento debe actualizarse junto con él.

---

## 1. Visión general

El microservicio no autentica por sí mismo: el API Gateway valida el JWT del jugador e inyecta su identidad en la cabecera `X-Player-Id`. El servicio expone la API pública bajo `/api/v1/matchmaking`, una API interna bajo `/internal/v1/matchmaking` (protegida por `X-Internal-Token`), publica eventos en RabbitMQ y persiste su estado en Redis (perfil `compose`).

```mermaid
flowchart LR
    Cliente["Cliente / Frontend de juego"]
    Gateway["API Gateway<br/>(valida JWT, inyecta X-Player-Id)"]

    subgraph MS["Microservicio Matchmaking"]
        API["adapter/in/web<br/>MatchmakingController"]
        SCH["adapter/in/scheduler<br/>CycleScheduler"]
        APP["application/service<br/>casos de uso"]
        LIST["adapter/in/messaging<br/>PartidaFinalizadaListener"]
        PUB["adapter/out/broker<br/>BrokerPublisher"]
    end

    Redis[("Redis<br/>claves mm:*")]
    Rabbit["RabbitMQ<br/>killer.matchmaking / killer.gameserver"]
    Progreso["Progreso<br/>GET /api/v1/players/{id}/rating"]
    Orquestador["Orquestador<br/>POST /api/v1/servers/allocate<br/>DELETE /api/v1/servers/{id}/reservation"]
    GameSim["game-sim<br/>publica partida.finalizada"]

    Cliente --> Gateway --> API
    SCH --> APP
    API --> APP
    LIST --> APP
    APP --> Redis
    APP --> Progreso
    APP --> Orquestador
    APP --> PUB --> Rabbit
    GameSim --> Rabbit --> LIST
```

**Participantes externos:**

| Sistema | Rol en los flujos | Adaptador |
|---|---|---|
| Redis | Almacén de tickets, colas, partidas y relaciones jugador→ticket/partida | [`RedisStore`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/redis/RedisStore.java) |
| RabbitMQ | Transporte de eventos (`partida.creada`, `ticket.cancelado`, `ticket.expirado`) y entrada de `partida.finalizada` | [`RabbitBrokerClient`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/rabbit/RabbitBrokerClient.java), [`RabbitMessagingConfig`](../src/main/java/com/killerprotocol/matchmaking/config/RabbitMessagingConfig.java) |
| Progreso | Fuente de ratings de jugadores (solo modo `RANKED`) | [`ProgressClient`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/progress/ProgressClient.java) |
| Orquestador | Asignación y liberación de servidores de juego | [`OrchestratorHttp`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/orchestrator/OrchestratorHttp.java) |

El dispatcher de eventos por defecto es `memory` ([`InMemoryBrokerClient`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/broker/InMemoryBrokerClient.java)); con `matchmaking.events.broker=rabbit` se activan los adaptadores reales.

---

## 2. Alta de ticket

`POST /api/v1/matchmaking/tickets` encola un grupo de jugadores (party) para buscar partida.

```mermaid
sequenceDiagram
    autonumber
    participant C as Cliente
    participant G as API Gateway
    participant K as MatchmakingController
    participant F as FindMatchService
    participant S as MatchmakingStore

    C->>G: POST /api/v1/matchmaking/tickets (X-Player-Id)
    G->>K: reenvía con identidad del jugador
    K->>K: requireMiembro: el solicitante debe estar en members
    K->>F: findMatch(solicitante, party, mode, region, latencyMs)
    F->>F: validar: solicitante, party, mode, region y latencyMs
    F->>S: findActiveTicketOf / findActiveMatch por cada miembro
    alt Algún miembro tiene ticket activo o partida activa
        S-->>F: presente
        F-->>K: JugadorOcupadoException → 409 conflicto-de-estado
    else Todos libres
        F->>F: new Ticket(WAITING, id UUID, party, mode, region, latencyMs, now)
        F->>S: save(ticket)
        F-->>K: Ticket
        K-->>C: 202 Accepted + TicketResponse
    end
```

Puntos clave:

- El ticket nace en estado `WAITING` con `createdAt = now` y un `id` aleatorio; el `party` recibe un identificador `party-<UUID>` ([`MatchmakingController`](../src/main/java/com/killerprotocol/matchmaking/adapter/in/web/MatchmakingController.java)).
- La verificación de ocupación rechaza con `409` si algún miembro ya tiene un ticket activo (`WAITING`/`MATCHED`) o una partida activa.
- El controlador devuelve `202 Accepted`: el emparejamiento ocurre después, en el ciclo periódico.
- El solicitante debe formar parte de `members`; en caso contrario se responde `403 acceso-denegado` ([`ApiExceptionHandler`](../src/main/java/com/killerprotocol/matchmaking/adapter/in/web/ApiExceptionHandler.java)).

---

## 3. Ciclo de emparejamiento

El ciclo lo dispara [`CycleScheduler`](../src/main/java/com/killerprotocol/matchmaking/adapter/in/scheduler/CycleScheduler.java): `@Scheduled(fixedDelayString = "${matchmaking.cycle-delay-ms:2000}")` con `@SchedulerLock` (ShedLock, nombre configurable, por defecto `matchmaking-cycle`) para que solo una instancia ejecute cada tick. También puede ejecutarse manualmente vía `POST /internal/v1/matchmaking/cycle` ([`InternalCycleController`](../src/main/java/com/killerprotocol/matchmaking/adapter/in/web/InternalCycleController.java)).

El orden real está en [`RunCycleService.ejecutar()`](../src/main/java/com/killerprotocol/matchmaking/application/service/RunCycleService.java):

```mermaid
sequenceDiagram
    autonumber
    participant SCH as CycleScheduler
    participant R as RunCycleService
    participant S as MatchmakingStore
    participant B as MatchBuilder
    participant P as Progreso (RatingProvider)
    participant O as Orquestador (ServerAllocator)
    participant E as EventPublisher

    SCH->>R: runCycle(observador de métricas)
    loop Por cada GameMode
        R->>S: findWaiting(mode) para descubrir regiones
        loop Por cada región
            R->>S: findWaiting(mode, region)
            R->>R: expirarVencidos: waitedSec > maxWaitSec(mode)
            R->>S: save(ticket EXPIRED) + eventos.ticketExpirado
            R->>R: asignarRatingSiCorresponde (solo RANKED)
            loop Cada ticket sin rating
                R->>P: ratingOf(miembro) (promedio del grupo)
                R->>S: save(ticket con rating)
            end
            loop Hasta que no queden grupos
                R->>B: buildMatch(waiting, política del modo, now)
                B-->>R: grupo (10 jugadores, 5+5) o vacío
                R->>O: servers.allocate(region)
                R->>R: formarPartida: builder.id().mode().map().region().server().jugadores().teams().createdAt().build()
                R->>S: commitMatch(partida, tickets)
                alt commit OK (1)
                    R->>S: saveMatch(partida)
                    R->>E: events.partidaCreada(partida)
                    Note over R: El grupo se retira de la lista de espera
                else commit fallido (0)
                    R->>O: servers.release(server)
                    Note over R: Se descarta el grupo y se reintenta el siguiente
                end
            end
        end
    end
    R->>R: métricas.registrar(partidasCreadas, expirados)
    R-->>SCH: List<Partida> creada
```

Fases del ciclo, en orden:

1. **Expiración** (`expirarVencidos`): por cada ticket en espera se calcula `waitedSec(now)`; si supera `settings.maxWaitSec(mode)` (`300` s para `RANKED`, `120` s para `ARCADE`), el ticket pasa a `EXPIRED`, se persiste y se publica `ticket.expirado`.
2. **Asignación de rating** (`asignarRatingSiCorresponde`): solo en `RANKED`. Para cada ticket sin rating se consulta [`ProgressClient`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/progress/ProgressClient.java) para cada miembro, se guarda el promedio redondeado y se persiste. Si Progreso no responde (`RatingUnavailableException`) el ticket **se omite** en ese ciclo. Si el jugador es desconocido (404), Progreso devuelve el rating por defecto (`1000`).
3. **Emparejamiento** ([`MatchBuilder.buildMatch`](../src/main/java/com/killerprotocol/matchmaking/application/service/MatchBuilder.java)): agrupación voraz — el primer ticket actúa como ancla y se añaden candidatos mientras el grupo no llegue a 10 jugadores y la política del modo lo permita. Al llegar a 10 se reparte en dos equipos de 5 con *backtracking*. Ver sección 3.1.
4. **Formación de la partida** (`formarPartida`):
   - **Mapa round-robin**: `chooseMap(mode, mapIndex)` recorre la lista de mapas del modo (`Bunker`, `Refinery`, `Terminal` para `RANKED`; `Arena`, `Docks` para `ARCADE`) usando `index % tamaño`.
   - **Reserva**: `servers.allocate(region)` pide un servidor al orquestador (reintentos con backoff; `503` → `NoServerAvailableException`).
   - **Construcción**: [`PartidaBuilder`](../src/main/java/com/killerprotocol/matchmaking/domain/builder/PartidaBuilder.java) (fabricada según el modo por [`PartidaBuilderFactory`](../src/main/java/com/killerprotocol/matchmaking/domain/builder/PartidaBuilderFactory.java)) recibe `id` (UUID), modo, mapa, región, servidor, jugadores (ordenados por `createdAt`, con rating), equipos `teamA`/`teamB` y `createdAt`.
   - **Commit atómico**: `store.commitMatch(partida, tickets)` ejecuta el script Lua [`commit-match.lua`](../src/main/resources/redis/commit-match.lua).
   - Si el commit tiene éxito: `store.saveMatch(partida)` y `events.partidaCreada(partida)`; el grupo se retira de la lista de espera.
   - Si el commit falla (`0`): `servers.release(server)` y se descarta el grupo.
5. **Métricas**: `metricas.registrar(partidasCreadas, expirados)` y la duración del ciclo observada por [`CycleScheduler`](../src/main/java/com/killerprotocol/matchmaking/adapter/in/scheduler/CycleScheduler.java) (`runCycle(observador)`).

**Manejo de fallos** (en `RunCycleService.ejecutar()`):

| Fallo | Comportamiento |
|---|---|
| `NoServerAvailableException` (orquestador caído o sin servidores) | Se libera la reserva (`servers.release`) y el grupo se retira de la lista de espera; el ciclo continúa con el siguiente grupo. |
| `TicketConflictException` (conflicto de versión en el commit) | Se descarta el grupo y se continúa; el commit devuelve `false`, se libera el servidor y el siguiente ciclo reevalúa los tickets. |
| `RuntimeException` genérica | Se registra el fallo (`logFalloGrupo`), se descarta el grupo y el ciclo continúa. |
| `RatingUnavailableException` (Progreso caído) | El ticket se omite en la asignación de rating; no bloquea el resto del ciclo. |

### 3.1 Agrupación voraz y reparto 5+5

[`MatchBuilder.buildMatch`](../src/main/java/com/killerprotocol/matchmaking/application/service/MatchBuilder.java) opera sobre la lista de tickets ordenada (por `createdAt`):

```mermaid
flowchart TD
    A["Lista de candidatos en espera"] --> B["Tomar el primer ticket como ancla"]
    B --> C{"¿Party compatible<br/>con la política del modo?"}
    C -- no --> D["Descartar candidato para este grupo"]
    C -- sí --> E{"¿El grupo llegaría<br/>a más de 10 jugadores?"}
    E -- sí --> D
    E -- no --> F["Añadir al grupo"]
    F --> G{"¿Grupo == 10 jugadores?"}
    G -- no --> B
    G -- sí --> H["Repartir 5+5 con backtracking<br/>(repartirParties)"]
    H --> I{"¿Reparto exacto 5+5?"}
    I -- no --> J["Grupo inválido: Optional.empty()"]
    I -- sí --> K["MatchGroup: tickets + teamA + teamB"]
    D --> L{"¿Quedan candidatos?"}
    K --> M["Devolver grupo al ciclo"]
    J --> M
    L -- sí --> B
    L -- no --> N["Optional.empty(): sin emparejamiento posible"]
```

- **Política por modo** ([`RatingPolicies`](../src/main/java/com/killerprotocol/matchmaking/domain/policy/RatingPolicies.java)):
  - `RANKED` ([`RankedPolicy`](../src/main/java/com/killerprotocol/matchmaking/domain/policy/RankedPolicy.java)): `|ratingA − ratingB| ≤ baseGap + growthPerSec · waitedSec` (por defecto `100 + 2·espera`). Requiere rating en ambos tickets.
  - `ARCADE` ([`ArcadePolicy`](../src/main/java/com/killerprotocol/matchmaking/domain/policy/ArcadePolicy.java)): ambos tickets con `latencyMs ≤ maxLatencyMs` (por defecto `120`).
- **Reparto 5+5**: los tickets se ordenan por tamaño de party (mayor primero) y `repartirParties` intenta colocar cada party en el equipo A o B con *backtracking*; solo se acepta el grupo si la suma exacta es 5+5 y no hay jugadores duplicados.

---

## 4. Máquina de estados del ticket

Definida en [`domain/state/`](../src/main/java/com/killerprotocol/matchmaking/domain/state/TicketState.java) (`Waiting`, `Matched`, `Cancelled`, `Expired`) y verificada en [`TicketStateTransitionsTest`](../src/test/java/com/killerprotocol/matchmaking/domain/state/TicketStateTransitionsTest.java): solo `Waiting` admite transiciones; `Matched`, `Cancelled` y `Expired` son terminales.

```mermaid
stateDiagram-v2
    [*] --> WAITING : nuevo ticket (FindMatchService)
    WAITING --> MATCHED : emparejar (ciclo)
    WAITING --> CANCELLED : cancelar (jugador)
    WAITING --> EXPIRED : expirar (ciclo, waitedSec > maxWaitSec)
    MATCHED --> [*] : terminal
    CANCELLED --> [*] : terminal
    EXPIRED --> [*] : terminal
```

- Las transiciones se modelan con el patrón Estado: cada estado implementa `cancelar`, `emparejar` y `expirar`; la implementación por defecto lanza `TransicionInvalidaException` ([`TicketState`](../src/main/java/com/killerprotocol/matchmaking/domain/state/TicketState.java)).
- Cualquier intento de transición inválida sobre un ticket en estado terminal devuelve `409 conflicto-de-estado` vía [`ApiExceptionHandler`](../src/main/java/com/killerprotocol/matchmaking/adapter/in/web/ApiExceptionHandler.java) (p. ej. cancelar un ticket ya `MATCHED`).
- Al emparejar, el ticket fija su `partidaId` y su versión se incrementa en el commit (control optimista; ver sección 9).

---

## 5. Cancelación y expiración

### 5.1 Cancelación (`DELETE /api/v1/matchmaking/tickets/{ticketId}`)

[`CancelService`](../src/main/java/com/killerprotocol/matchmaking/application/service/CancelService.java): busca el ticket (`404` si no existe), verifica que el solicitante pertenezca al party (`403` si no), ejecuta `ticket.cancelar()` → `CANCELLED`, persiste y publica el evento.

```mermaid
sequenceDiagram
    autonumber
    participant C as Cliente
    participant K as MatchmakingController
    participant CA as CancelService
    participant S as MatchmakingStore
    participant E as EventPublisher

    C->>K: DELETE /api/v1/matchmaking/tickets/{ticketId}
    K->>CA: cancel(ticketId, solicitante)
    CA->>S: findById(ticketId)
    alt Ticket inexistente
        CA-->>K: TicketNoEncontradoException → 404 ticket-no-encontrado
    else Solicitante no es miembro
        CA-->>K: AccesoDenegadoException → 403 acceso-denegado
    else Ticket en estado no terminal
        CA->>CA: ticket.cancelar() → CANCELLED
        CA->>S: save(ticket)
        CA->>E: events.ticketCancelado(ticket)
        CA-->>K: Ticket (estado CANCELLED)
        K-->>C: 204 No Content
    end
```

Evento emitido: `ticket.cancelado` (routing key `ticket.cancelado`) con payload [`ticket.cancelado.example.json`](../src/test/resources/contract/ticket.cancelado.example.json).

### 5.2 Expiración (ciclo)

Si un ticket lleva esperando más de `maxWaitSec(mode)` (`300` s `RANKED`, `120` s `ARCADE`), el ciclo lo expira: `ticket.expirar()` → `EXPIRED`, `store.save(ticket)` y evento `ticket.expirado` (payload [`ticket.expirado.example.json`](../src/test/resources/contract/ticket.expirado.example.json)). El ticket sale de la cola y sus claves `mm:player:*:ticket` se eliminan en el siguiente guardado (ver sección 9).

---

## 6. Cierre de partida

`game-sim` publica `partida.finalizada` en el exchange topic `killer.gameserver`; el binding con routing key `partida.finalizada` enruta a la cola duradera `matchmaking.partida.finalizada`, atendida por [`PartidaFinalizadaListener`](../src/main/java/com/killerprotocol/matchmaking/adapter/in/messaging/PartidaFinalizadaListener.java).

```mermaid
sequenceDiagram
    autonumber
    participant GS as game-sim
    participant EX as Exchange killer.gameserver
    participant Q as Cola matchmaking.partida.finalizada
    participant L as PartidaFinalizadaListener
    participant FS as FinishPartidaService
    participant S as RedisStore
    participant R as Redis (Lua release-partida)

    GS->>EX: publish routingKey=partida.finalizada
    EX->>Q: binding partida.finalizada
    Q->>L: escuchar(PartidaFinalizadaEvent)
    L->>L: validar eventId / partidaId / jugadores
    L->>L: idempotencia: eventId ya procesado → ignorar
    L->>FS: onPartidaFinalizada(PartidaId, jugadores)
    FS->>S: releasePartida(partidaId, jugadores)
    S->>R: script release-partida.lua<br/>(DEL mm:player:*:partida + marcar :terminada)
    S->>S: retirar ticket MATCHED del jugador
    FS-->>L: OK
    Note over Q: Fallo sin reencolar (defaultRequeueRejected=false)<br/>→ DLQ matchmaking.partida.finalizada.dlq
```

Puntos clave:

- **Idempotencia por `eventId`**: el listener mantiene un conjunto en memoria (`procesados`); un `eventId` repetido se ignora. Si el procesamiento falla, el `eventId` se libera para permitir reintentos.
- **Validaciones**: sin `eventId` el evento se descarta (warn); sin `partidaId` o sin jugadores se lanza excepción (el evento va a la DLQ tras agotar reintentos).
- **DLQ**: la cola `matchmaking.partida.finalizada` está enlazada al exchange `killer.matchmaking.dlq` con routing key `matchmaking.partida.finalizada.dlq` (cola `matchmaking.partida.finalizada.dlq`); el contenedor usa `defaultRequeueRejected=false`, por lo que un fallo no reencola: el mensaje termina en la DLQ tras los reintentos configurados.
- **Liberación** ([`FinishPartidaService`](../src/main/java/com/killerprotocol/matchmaking/application/service/FinishPartidaService.java) → [`RedisStore.releasePartida`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/redis/RedisStore.java)): el script Lua [`release-partida.lua`](../src/main/resources/redis/release-partida.lua) borra las relaciones `mm:player:{jugador}:partida`, marca la partida como `terminada` (conservando TTL) y el servicio retira el ticket `MATCHED` del jugador. Los jugadores quedan **liberados para reencolar** un nuevo ticket.
- El payload de entrada sigue el ejemplo [`partida.finalizada.example.json`](../src/test/resources/contract/partida.finalizada.example.json).

---

## 7. Reconexión

`GET /api/v1/matchmaking/players/me/active-match` permite a un jugador recuperar los datos de su partida activa tras una desconexión.

```mermaid
sequenceDiagram
    autonumber
    participant C as Cliente
    participant K as MatchmakingController
    participant RS as ReconnectService
    participant S as MatchmakingStore

    C->>K: GET /api/v1/matchmaking/players/me/active-match
    K->>RS: reconnect(solicitante)
    RS->>S: findActiveMatch(playerId)
    alt Partida activa
        S-->>RS: Optional<Partida>
        RS-->>K: Partida
        K-->>C: 200 OK + PartidaResponse
    else Sin partida activa
        S-->>RS: Optional.empty()
        RS-->>K: Optional.empty()
        K-->>C: 404 partida-no-activa (PartidaNoActivaException)
    end
```

- [`ReconnectService`](../src/main/java/com/killerprotocol/matchmaking/application/service/ReconnectService.java) delega en `store.findActiveMatch(playerId)`, que en Redis resuelve `mm:player:{jugador}:partida` → `mm:partida:{partidaId}` (ambas con TTL).
- Si el jugador no tiene partida activa, el controlador lanza `PartidaNoActivaException` → `404 partida-no-activa`.

---

## 8. Topología de eventos

Fuente: [`RabbitMessagingConfig`](../src/main/java/com/killerprotocol/matchmaking/config/RabbitMessagingConfig.java) (topología declarada) y [`BrokerPublisher`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/broker/BrokerPublisher.java) (routing keys). Los payloads siguen los ejemplos de [`src/test/resources/contract/`](../src/test/resources/contract/).

| Routing key | Exchange | Consumidor | Payload |
|---|---|---|---|
| `partida.creada` | `killer.matchmaking` (topic) | game-sim / notificador del cliente | [`partida.creada.example.json`](../src/test/resources/contract/partida.creada.example.json) |
| `ticket.cancelado` | `killer.matchmaking` (topic) | consumidores de ciclo de vida del ticket | [`ticket.cancelado.example.json`](../src/test/resources/contract/ticket.cancelado.example.json) |
| `ticket.expirado` | `killer.matchmaking` (topic) | consumidores de ciclo de vida del ticket | [`ticket.expirado.example.json`](../src/test/resources/contract/ticket.expirado.example.json) |
| `partida.finalizada` | `killer.gameserver` (topic) | Matchmaking: cola `matchmaking.partida.finalizada` → `PartidaFinalizadaListener` | [`partida.finalizada.example.json`](../src/test/resources/contract/partida.finalizada.example.json) |

Detalles de la topología declarada:

- **Exchanges**: `killer.matchmaking` y `killer.gameserver` (topic, durables), `killer.matchmaking.dlq` (direct, durable) para dead letters.
- **Colas**: `matchmaking.partida.finalizada` (durable, DLX `killer.matchmaking.dlq`, DLK `matchmaking.partida.finalizada.dlq`) y `matchmaking.partida.finalizada.dlq`.
- **Publicación**: `BrokerPublisher` serializa el evento a JSON y publica vía [`RabbitBrokerClient.publish`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/rabbit/RabbitBrokerClient.java) (exchange `killer.matchmaking`) con reintentos (`matchmaking.events.max-attempts`, backoff exponencial ×2). Tras agotar los intentos registra el fallo en la métrica `matchmaking.events.publish.failed`.
- **Consumo**: el contenedor listener usa reintentos con backoff exponencial (`matchmaking.events.max-attempts`, `initial-backoff-ms`) y `defaultRequeueRejected=false`: los mensajes fallidos van a la DLQ.

---

## 9. Persistencia en Redis

Fuente: [`RedisStore`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/redis/RedisStore.java) (perfil `compose`), scripts [`commit-match.lua`](../src/main/resources/redis/commit-match.lua) y [`release-partida.lua`](../src/main/resources/redis/release-partida.lua).

### 9.1 Claves

| Patrón | Tipo | Contenido | TTL |
|---|---|---|---|
| `mm:ticket:{ticketId}` | hash | `id`, `partyId`, `members` (CSV), `mode`, `region`, `latencyMs`, `createdAt`, `rating`, `state`, `partidaId`, `version` | `max(maxWaitSec, 60) × 2` segundos (mín. 120 s) |
| `mm:queue:{MODE}` | zset | tickets en espera; score = `createdAt` (epoch ms), member = `ticketId` | sin TTL explícito (se sanea al leer y al cambiar de estado) |
| `mm:partida:{partidaId}` | string | partida serializada a JSON (equipos, servidor, reglas anti-cheat) | `matchmaking.partida-ttl-hours` (por defecto 3 h) |
| `mm:player:{playerId}:ticket` | string | `ticketId` del ticket activo del jugador | mismo TTL que el ticket |
| `mm:player:{playerId}:partida` | string | `partidaId` de la partida activa del jugador | TTL de la partida |
| `mm:partida:{partidaId}:terminada` | string | marca de trazabilidad creada por `release-partida.lua` | TTL de la partida |

### 9.2 Scripts Lua

- **`commit-match.lua`** (commit atómico con control de versiones): en la **fase 1** verifica que todos los tickets estén en `WAITING` y su campo `version` coincida con la esperada; si no, devuelve `0`. En la **fase 2** escribe de forma atómica: cada ticket pasa a `MATCHED` con `partidaId` y `version + 1`, se retira de la cola zset, se crean las relaciones `mm:player:{miembro}:partida` con TTL y se guarda `mm:partida:{partidaId}` con su TTL. Devuelve `1`.
- **`release-partida.lua`** (cierre idempotente): borra las relaciones `mm:player:{jugador}:partida` y marca `mm:partida:{partidaId}:terminada` con TTL.

```lua
-- commit-match.lua (fragmento): verificación + bump de versión
local estado = redis.call('HGET', claveTicket, 'state')
local versionActual = tonumber(redis.call('HGET', claveTicket, 'version') or '0')
if estado ~= 'WAITING' or versionActual ~= versionEsperada then
    return 0
end
```

Si el commit devuelve `0` (conflicto de versión), [`RunCycleService`](../src/main/java/com/killerprotocol/matchmaking/application/service/RunCycleService.java) libera la reserva del servidor y descarta el grupo; el ticket no se marca como `MATCHED` y permanece disponible para el siguiente ciclo.

---

## 10. Perfil demo

El perfil `demo` (`application-demo.yml`) arranca [`StubServers`](../src/main/java/com/killerprotocol/matchmaking/demo/StubServers.java) a través de [`DemoConfig`](../src/main/java/com/killerprotocol/matchmaking/demo/DemoConfig.java): dos servidores HTTP embebidos (`com.sun.net.httpserver`) que simulan los sistemas externos, sin infraestructura real:

| Stub | Puerto (por defecto) | Endpoint simulado | Comportamiento |
|---|---|---|---|
| Progreso | `9091` (`stub.progreso.port`) | `GET /api/v1/players/{id}/rating` | Rating determinista `1000 + (hash % 500)`; jugadores `desconocido-*` → `404`, `caidos-*` → `503` |
| Orquestador | `9092` (`stub.orquestador.port`) | `POST /api/v1/servers/allocate` | Reserva un servidor `gs-N` (host `10.0.3.N`, puerto `27015`, token `token-demo-N`); `503` si se marca `SERVER_UNAVAILABLE` |
| Orquestador | `9092` | `DELETE /api/v1/servers/{id}/reservation` | Libera la reserva (204) |

- [`DemoConfig`](../src/main/java/com/killerprotocol/matchmaking/demo/DemoConfig.java) registra los beans `progresoBaseUrl` y `orchestratorBaseUrl`, que [`ProgressClient`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/progress/ProgressClient.java) y [`OrchestratorHttp`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/orchestrator/OrchestratorHttp.java) usan como URLs efectivas en el perfil `demo` (con reintentos y backoff idénticos al perfil `compose`).
- En `demo` el broker de eventos es `memory` (`matchmaking.events.broker=memory`): los eventos se registran en memoria en lugar de publicarse en RabbitMQ.
- El ciclo de emparejamiento se activa con `matchmaking.cycle.full=true` (expiración y commit con versiones), igual que en `compose`.

Para ejecutarlo: `./mvnw spring-boot:run -Dspring-boot.run.profiles=demo`.

---

## Referencias cruzadas

- Contrato de API: [`docs/api.md`](api.md) y [`openapi.yaml`](../openapi.yaml).
- Arquitectura hexagonal: [`docs/arquitectura.md`](arquitectura.md).
- Configuración: [`docs/configuracion.md`](configuracion.md).
- Pruebas: [`docs/pruebas.md`](pruebas.md).
