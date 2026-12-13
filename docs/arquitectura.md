## 1. Contexto (C4 nivel 1)

El microservicio **Matchmaking** vive en la frontera entre el cliente, la plataforma y los sistemas de juego. El cliente web nunca llama directamente al servicio: todas las solicitudes pasan por el **API Gateway**, que autentica al jugador e inyecta su identidad en la cabecera `X-Player-Id`. El servicio no valida credenciales ni gestiona sesiones propias: confía en la identidad que le entrega el Gateway y la traduce a un `PlayerId` en [`PlayerIdentityFilter`](../src/main/java/com/killerprotocol/matchmaking/adapter/in/web/PlayerIdentityFilter.java).

```mermaid
flowchart LR
    subgraph Cliente
        WEB["Cliente web<br/>(SPA)"]
    end

    subgraph Plataforma
        GW["API Gateway<br/>inyecta X-Player-Id"]
        MM["Matchmaking<br/>Java 21 / Spring Boot 3.5"]
    end

    subgraph SistemasExternos
        REDIS[("Redis<br/>tickets, colas,<br/>partidas")]
        RABBIT["RabbitMQ<br/>eventos de dominio"]
        PROG["Progreso<br/>ratings de jugadores"]
        ORQ["Orquestador /<br/>game-sim"]
    end

    WEB -->|"HTTPS"| GW
    GW -->|"HTTP + X-Player-Id"| MM
    MM -->|"almacén y commit atómico"| REDIS
    MM -->|"partida.creada, ticket.cancelado, ticket.expirado"| RABBIT
    RABBIT -->|"partida.finalizada"| MM
    MM -->|"GET rating (cabecera X-Internal-Token)"| PROG
    MM -->|"asignar/liberar servidor"| ORQ
    ORQ -->|"partida.finalizada"| RABBIT
```

Puntos clave del contexto:

- **Identidad:** la autenticación es responsabilidad del Gateway. El filtro [`PlayerIdentityFilter`](../src/main/java/com/killerprotocol/matchmaking/adapter/in/web/PlayerIdentityFilter.java) exige `X-Player-Id` en toda ruta `/api/v1/**` (salvo rutas públicas como `/api/v1/salud` y `/actuator`) y responde `401` con problema RFC 7807 si falta. El resultado se materializa como `Authentication` con `ROLE_PLAYER`.
- **Tráfico interno:** las rutas `/internal/**` (p. ej. [`InternalCycleController`](../src/main/java/com/killerprotocol/matchmaking/adapter/in/web/InternalCycleController.java)) se protegen con la cabecera `X-Internal-Token` ([`InternalTokenFilter`](../src/main/java/com/killerprotocol/matchmaking/adapter/in/web/InternalTokenFilter.java)), el mismo secreto que el servicio reenvía a Progreso y al Orquestador.
- **Sistemas de juego:** el Orquestador reserva servidores y `game-sim` notifica el final de partida, que entra por RabbitMQ y cierra la partida en el servicio ([flujos.md](flujos.md#6-cierre-de-partida)).

## 2. Contenedores (C4 nivel 2)

El stack de despliegue se declara en [`docker-compose.yml`](../docker-compose.yml) y la imagen se construye con [`Dockerfile`](../Dockerfile) (build multistage, runtime `eclipse-temurin:21-jre`, usuario sin privilegios). Cuatro contenedores, dos perfiles de Compose (`compose` y `demo`):

```mermaid
flowchart TB
    subgraph Host["Host / orquestador de despliegue"]
        subgraph PerfilCompose["Perfil compose (default)"]
            MM["matchmaking<br/>ghcr.io/…/matchmaking-microservice<br/>puerto 8082"]
            REDIS[("redis:7-alpine<br/>volumen redis-data<br/>appendonly yes")]
            RABBIT["rabbitmq:3.13-management-alpine<br/>5672 AMQP · 15672 mgmt<br/>volumen rabbitmq-data"]
            MM -->|"REDIS_HOST / REDIS_PORT"| REDIS
            MM -->|"RABBITMQ_HOST / RABBITMQ_PORT"| RABBIT
        end
        subgraph PerfilDemo["Perfil demo (alternativo)"]
            DEMO["matchmaking-demo<br/>SPRING_PROFILES_ACTIVE=demo<br/>StubServers :9091/:9092 embebidos"]
        end
        EXT["Progreso (:9091)<br/>Orquestador (:9092)"]
    end

    DEMO -.->|"simula por HTTP"| EXT
    MM -.->|"depende de service_healthy<br/>redis y rabbitmq"| REDIS
    MM -.->|"depende de service_healthy<br/>redis y rabbitmq"| RABBIT
```

Detalles de cableado (no se repiten aquí los comandos de despliegue):

- **Dependencias de arranque:** el servicio `matchmaking` declara `depends_on` con `condition: service_healthy` sobre `redis` y `rabbitmq`; su `healthcheck` consulta `/actuator/health/readiness`, que incluye el indicador del almacén (ver §6 y [`configuracion.md`](configuracion.md)).
- **Progreso y el Orquestador** no forman parte del compose: deben existir fuera del stack y se apuntan con `PROGRESS_BASE_URL` / `ORCHESTRATOR_BASE_URL` (en `demo`, [`StubServers`](../src/main/java/com/killerprotocol/matchmaking/demo/StubServers.java) simula ambos).
- **Imagen:** el compose resuelve `GHCR_IMAGE`/`GHCR_TAG` y la publica [`docker.yml`](../.github/workflows/docker.yml); las etiquetas y el flujo de publicación están en [`despliegue.md`](despliegue.md) (sección *Etiquetas de imagen en GHCR*) y [`ci-cd.md`](ci-cd.md).

El detalle completo de servicios, perfiles, volúmenes y despliegue de la imagen vive en [`despliegue.md`](despliegue.md); aquí sólo se documenta la topología de contenedores.

## 3. Componentes hexagonales

El sentido de dependencia es **`adapter → application → domain`**, sin excepciones: el dominio no conoce a la aplicación ni a los adaptadores; la aplicación sólo conoce puertos y dominio; los adaptadores implementan puertos de entrada o consumen puertos de salida. El ensamblado (qué adaptador se cablea en cada perfil) vive en [`config/`](../src/main/java/com/killerprotocol/matchmaking/config/) —raíz de composición [`MatchmakingConfig`](../src/main/java/com/killerprotocol/matchmaking/config/MatchmakingConfig.java)—, nunca en las capas core.

```mermaid
flowchart LR
    subgraph ADAPTADORES["adapter (entrada y salida)"]
        INWEB["in/web<br/>controllers + filtros"]
        INSCHED["in/scheduler<br/>CycleScheduler"]
        INMSG["in/messaging<br/>PartidaFinalizadaListener"]
        OUTMEM["out/memory<br/>store y eventos en memoria"]
        OUTREDIS["out/redis<br/>RedisStore + scripts Lua"]
        OUTBRK["out/broker + out/rabbit<br/>BrokerPublisher, RabbitBrokerClient"]
        OUTPROG["out/progress<br/>ProgressClient + decoradores"]
        OUTORQ["out/orchestrator<br/>OrchestratorHttp"]
        OUTOBS["out/observability<br/>MatchmakingMetrics"]
        OUTHEALTH["out/health<br/>StoreHealthIndicator"]
    end

    subgraph APLICACION["application"]
        PORTIN["port/in<br/>casos de uso"]
        PORTOUT["port/out<br/>puertos de salida"]
        SERVICE["service<br/>servicios + MatchBuilder"]
        EVENTS["event<br/>contratos de eventos"]
    end

    subgraph DOMINIO["domain"]
        MODEL["model"]
        STATE["state"]
        POLICY["policy"]
        BUILDER["builder"]
        EXC["exception"]
    end

    CONFIG["config (composición)"]

    INWEB --> PORTIN
    INSCHED --> PORTIN
    INMSG --> PORTIN
    SERVICE --> PORTOUT
    SERVICE --> MODEL
    SERVICE --> POLICY
    SERVICE --> BUILDER
    SERVICE --> STATE
    OUTMEM --> PORTOUT
    OUTREDIS --> PORTOUT
    OUTBRK --> PORTOUT
    OUTBRK --> EVENTS
    OUTPROG --> PORTOUT
    OUTORQ --> PORTOUT
    OUTOBS --> PORTOUT
    OUTHEALTH --> PORTOUT
    CONFIG --> PORTIN
    CONFIG --> SERVICE
    CONFIG --> ADAPTADORES
```

### 3.1 Puertos de entrada (casos de uso)

Definidos en [`application/port/in/`](../src/main/java/com/killerprotocol/matchmaking/application/port/in/); sus implementaciones son servicios puros en [`application/service/`](../src/main/java/com/killerprotocol/matchmaking/application/service/) (sin anotaciones Spring, ver §4):

| Puerto (caso de uso) | Servicio | Adaptador de entrada que lo invoca |
|---|---|---|
| [`FindMatchUseCase`](../src/main/java/com/killerprotocol/matchmaking/application/port/in/FindMatchUseCase.java) | [`FindMatchService`](../src/main/java/com/killerprotocol/matchmaking/application/service/FindMatchService.java) | [`MatchmakingController`](../src/main/java/com/killerprotocol/matchmaking/adapter/in/web/MatchmakingController.java) (`POST /api/v1/matchmaking/tickets`) |
| [`GetTicketUseCase`](../src/main/java/com/killerprotocol/matchmaking/application/port/in/GetTicketUseCase.java) | [`GetTicketService`](../src/main/java/com/killerprotocol/matchmaking/application/service/GetTicketService.java) | `MatchmakingController` (`GET /tickets/{ticketId}`) |
| [`CancelUseCase`](../src/main/java/com/killerprotocol/matchmaking/application/port/in/CancelUseCase.java) | [`CancelService`](../src/main/java/com/killerprotocol/matchmaking/application/service/CancelService.java) | `MatchmakingController` (`DELETE /tickets/{ticketId}`) |
| [`ReconnectUseCase`](../src/main/java/com/killerprotocol/matchmaking/application/port/in/ReconnectUseCase.java) | [`ReconnectService`](../src/main/java/com/killerprotocol/matchmaking/application/service/ReconnectService.java) | `MatchmakingController` (`GET /players/me/active-match`) |
| [`FinishPartidaUseCase`](../src/main/java/com/killerprotocol/matchmaking/application/port/in/FinishPartidaUseCase.java) | [`FinishPartidaService`](../src/main/java/com/killerprotocol/matchmaking/application/service/FinishPartidaService.java) | [`PartidaFinalizadaListener`](../src/main/java/com/killerprotocol/matchmaking/adapter/in/messaging/PartidaFinalizadaListener.java) (RabbitMQ) |
| [`RunCycleUseCase`](../src/main/java/com/killerprotocol/matchmaking/application/port/in/RunCycleUseCase.java) | [`RunCycleService`](../src/main/java/com/killerprotocol/matchmaking/application/service/RunCycleService.java) | [`CycleScheduler`](../src/main/java/com/killerprotocol/matchmaking/adapter/in/scheduler/CycleScheduler.java) y [`InternalCycleController`](../src/main/java/com/killerprotocol/matchmaking/adapter/in/web/InternalCycleController.java) (`POST /internal/v1/matchmaking/cycle`) |
| [`RunCycleWithMetricsUseCase`](../src/main/java/com/killerprotocol/matchmaking/application/port/in/RunCycleWithMetricsUseCase.java) | `RunCycleService` (misma clase) | `CycleScheduler` (observador de duración) |

### 3.2 Puertos de salida (adaptadores requeridos)

Definidos en [`application/port/out/`](../src/main/java/com/killerprotocol/matchmaking/application/port/out/). Cada uno tiene adaptadores reales y alternativos seleccionados por perfil:

| Puerto | Responsabilidad | Adaptadores | Perfil / condición |
|---|---|---|---|
| [`MatchmakingStore`](../src/main/java/com/killerprotocol/matchmaking/application/port/out/MatchmakingStore.java) | Persistencia de tickets, colas y partidas | [`RedisStore`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/redis/RedisStore.java) · [`InMemoryMatchmakingStore`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/memory/InMemoryMatchmakingStore.java) | `compose` · resto (`!compose`) |
| [`ServerAllocator`](../src/main/java/com/killerprotocol/matchmaking/application/port/out/ServerAllocator.java) | Asignación/liberación de servidores | [`OrchestratorHttp`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/orchestrator/OrchestratorHttp.java) · [`InMemoryServerAllocator`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/memory/InMemoryServerAllocator.java) | `demo`/`compose` · `!demo & !compose` |
| [`EventPublisher`](../src/main/java/com/killerprotocol/matchmaking/application/port/out/EventPublisher.java) | Publicación de eventos de dominio | [`BrokerPublisher`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/broker/BrokerPublisher.java) (sobre `BrokerClient`) · [`InMemoryEventPublisher`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/memory/InMemoryEventPublisher.java) | `@Primary` para eventos; `InMemoryEventPublisher` disponible en tests |
| [`RatingProvider`](../src/main/java/com/killerprotocol/matchmaking/application/port/out/RatingProvider.java) | Ratings de jugadores | [`CachedRatingProvider`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/progress/CachedRatingProvider.java) (`@Primary`, envuelve al concreto) · [`ProgressClient`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/progress/ProgressClient.java) · [`InMemoryRatingProvider`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/progress/InMemoryRatingProvider.java) | `demo`/`compose` para `ProgressClient`; `!demo & !compose` para el resto |
| [`CycleMetricsCollector`](../src/main/java/com/killerprotocol/matchmaking/application/port/out/CycleMetricsCollector.java) | Métricas del ciclo | [`MatchmakingMetrics`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/observability/MatchmakingMetrics.java) (Micrometer) · constante `NONE` | siempre; `NONE` cuando no hay registro |
| [`StoreHealth`](../src/main/java/com/killerprotocol/matchmaking/application/port/out/StoreHealth.java) | Disponibilidad del almacén para readiness | implementado por `RedisStore` y `InMemoryMatchmakingStore`; expuesto por [`StoreHealthIndicator`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/health/StoreHealthIndicator.java) (`@Component("matchmakingStore")`) | integrado en `/actuator/health/readiness` |

El puerto `EventPublisher` delega en [`BrokerClient`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/broker/BrokerClient.java), con dos implementaciones condicionales: [`RabbitBrokerClient`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/rabbit/RabbitBrokerClient.java) (`matchmaking.events.broker=rabbit`) e [`InMemoryBrokerClient`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/broker/InMemoryBrokerClient.java) (`matchmaking.events.broker=memory`, default).

## 4. Reglas de dependencia

[`HexagonalArchitectureTest`](../src/test/java/com/killerprotocol/matchmaking/architecture/HexagonalArchitectureTest.java) analiza todo el paquete `com.killerprotocol.matchmaking` con ArchUnit y verifica siete reglas:

| Regla | Qué prohíbe |
|---|---|
| `elDominioNoDependeDeOtrasCapasNiDeSpring` | `domain` → `application`, `adapter`, Spring, Spring Data Redis, Spring AMQP o clientes Redis/AMQP. |
| `laAplicacionNoDependeDeAdaptadoresNiDeSpring` | `application` → `adapter` o Spring (los servicios son POJOs cableados desde `config`). |
| `losAdaptadoresInNoDependenDeLosOut` | `adapter.in` → `adapter.out` (los adaptadores de entrada no hablan entre sí). |
| `losAdaptadoresOutNoDependenDeLosIn` | `adapter.out` → `adapter.in` (los de salida sólo reutilizan utilidades transversales, nunca adaptadores de entrada). |
| `losServiciosNoTienenAnotacionesDeSpring` | Toda clase terminada en `Service` no puede llevar `@Service`, `@Component`, `@Controller` ni `@RestController`. |
| `noExistenTiposDeAutenticacionPropia` | Ningún tipo puede tener nombres tipo `Auth*`, `Login*`, `Jwt*`, `Token*`, `Password*`, `Role*`, salvo los dos filtros permitidos: `PlayerIdentityFilter` e `InternalTokenFilter`. |
| `losAdaptadoresInDeMensajesNoDependenDeAdaptadoresOut` | `adapter.in.messaging` → `adapter.out`. |
| `shedLockNoSeUsaEnElNucleo` | `domain` y `application` no dependen de ShedLock ni de Spring Data Redis (el lock vive sólo en adaptadores/config). |

**Cómo falla el build si se viola una regla:** es una clase de test normal de JUnit 5. Si una regla se rompe, el test falla y, al ejecutarse en la fase `test` de Maven, `verify` falla con código distinto de cero; el job de CI bloquea el pull request y el push a `main` (ver [`pruebas.md`](pruebas.md) y la sección *Diagnóstico de fallos comunes* de [`ci-cd.md`](ci-cd.md)). El mensaje de ArchUnit señala la clase y el paquete implicados, de modo que la violación es localizable de inmediato.

## 5. Patrones de diseño

Resumen de los patrones presentes:

| Familia | Patrón | Rol principal | Clases |
|---|---|---|---|
| Creacional | Builder | Construcción paso a paso de `Partida` | [`PartidaBuilder`](../src/main/java/com/killerprotocol/matchmaking/domain/builder/PartidaBuilder.java), [`PartidaClasificatoriaBuilder`](../src/main/java/com/killerprotocol/matchmaking/domain/builder/PartidaClasificatoriaBuilder.java), [`PartidaArcadeBuilder`](../src/main/java/com/killerprotocol/matchmaking/domain/builder/PartidaArcadeBuilder.java), director [`RunCycleService`](../src/main/java/com/killerprotocol/matchmaking/application/service/RunCycleService.java) |
| Creacional | Factory Method | Fabricación de la política/builder por `GameMode` | [`PartidaBuilderFactory`](../src/main/java/com/killerprotocol/matchmaking/domain/builder/PartidaBuilderFactory.java), [`DefaultPartidaBuilderFactory`](../src/main/java/com/killerprotocol/matchmaking/domain/builder/DefaultPartidaBuilderFactory.java), [`RatingPolicyFactory`](../src/main/java/com/killerprotocol/matchmaking/domain/policy/RatingPolicyFactory.java), [`ConfigRatingPolicyFactory`](../src/main/java/com/killerprotocol/matchmaking/domain/policy/ConfigRatingPolicyFactory.java), [`FixedRatingPolicyFactory`](../src/main/java/com/killerprotocol/matchmaking/domain/policy/FixedRatingPolicyFactory.java) |
| Estructural | Adapter / Adaptee | `MatchmakingStore` sobre la API de Redis | Target [`MatchmakingStore`](../src/main/java/com/killerprotocol/matchmaking/application/port/out/MatchmakingStore.java), Adapter [`RedisStore`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/redis/RedisStore.java), Adaptee [`RedisClient`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/redis/RedisClient.java) ([`SpringRedisClient`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/redis/SpringRedisClient.java), [`InMemoryRedisClient`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/redis/InMemoryRedisClient.java)) |
| Estructural | Decorator | Ratings con caché y medición | Componente [`RatingProvider`](../src/main/java/com/killerprotocol/matchmaking/application/port/out/RatingProvider.java), decoradores [`CachedRatingProvider`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/progress/CachedRatingProvider.java) y [`MeteredRatingProvider`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/progress/MeteredRatingProvider.java), concreto [`ProgressClient`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/progress/ProgressClient.java) |
| Comportamiento | Strategy | Política de emparejamiento por modo | Estrategia [`RatingPolicy`](../src/main/java/com/killerprotocol/matchmaking/domain/policy/RatingPolicy.java), concretas [`RankedPolicy`](../src/main/java/com/killerprotocol/matchmaking/domain/policy/RankedPolicy.java) y [`ArcadePolicy`](../src/main/java/com/killerprotocol/matchmaking/domain/policy/ArcadePolicy.java), contexto [`RatingPolicies`](../src/main/java/com/killerprotocol/matchmaking/domain/policy/RatingPolicies.java) |
| Comportamiento | State | Ciclo de vida del ticket | Contexto [`Ticket`](../src/main/java/com/killerprotocol/matchmaking/domain/model/Ticket.java), estado [`TicketState`](../src/main/java/com/killerprotocol/matchmaking/domain/state/TicketState.java), concretos [`Waiting`](../src/main/java/com/killerprotocol/matchmaking/domain/state/Waiting.java), [`Matched`](../src/main/java/com/killerprotocol/matchmaking/domain/state/Matched.java), [`Cancelled`](../src/main/java/com/killerprotocol/matchmaking/domain/state/Cancelled.java), [`Expired`](../src/main/java/com/killerprotocol/matchmaking/domain/state/Expired.java) |
| Integración | Scheduler Lock | Un solo tick del ciclo en clusters | [`CycleScheduler`](../src/main/java/com/killerprotocol/matchmaking/adapter/in/scheduler/CycleScheduler.java) (`@SchedulerLock`) con [`ShedLockConfig`](../src/main/java/com/killerprotocol/matchmaking/config/ShedLockConfig.java) (RedisLockProvider, perfil `compose`) |

El detalle rol a rol de cada patrón no se duplica aquí: cada clase lleva su anotación Javadoc `Patrón: <nombre> — rol: <rol>` y la tabla completa está en el [README](../README.md#patrones-de-diseño-tabla-patrón--archivo).

## 6. Persistencia Redis

Implementada por [`RedisStore`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/redis/RedisStore.java) en el perfil `compose` (fuera de ese perfil, `InMemoryMatchmakingStore`). El modelo de claves y los TTL se detallan en [flujos.md](flujos.md#91-claves); resumen de familias:

| Patrón de clave | Tipo | TTL |
|---|---|---|
| `mm:ticket:{ticketId}` | hash (estado, versión, miembros…) | `max(maxWaitSec, 60) × 2` s |
| `mm:queue:{MODE}` | zset (score = `createdAt`) | sin TTL; se sanea al leer/cambiar de estado |
| `mm:partida:{partidaId}` | string JSON | `matchmaking.partida-ttl-hours` (default 3 h) |
| `mm:player:{playerId}:ticket` | string | mismo TTL que el ticket |
| `mm:player:{playerId}:partida` | string | TTL de la partida |

**Por qué el commit de partida es un script Lua.** El emparejamiento lee tickets, calcula equipos y reserva un servidor: entre la lectura y la escritura puede haber otro ciclo (o proceso) que haya modificado un ticket. [`commit-match.lua`](../src/main/resources/redis/commit-match.lua) resuelve la carrera en dos fases **atómicas** dentro del propio Redis:

1. **Verificación:** comprueba que todos los tickets estén en `WAITING` y que su campo `version` coincida con la esperada (control optimista). Si alguno no cumple, devuelve `0` y no toca nada.
2. **Escritura:** pasa los tickets a `MATCHED` con `partidaId` y `version + 1`, los retira de la cola, crea las relaciones `mm:player:{miembro}:partida` con TTL y guarda la partida.

El campo `version` lo incrementa [`Ticket`](../src/main/java/com/killerprotocol/matchmaking/domain/model/Ticket.java) en cada guardado; el script lo compara para detectar cambios concurrentes. Si el commit devuelve `0`, [`RunCycleService`](../src/main/java/com/killerprotocol/matchmaking/application/service/RunCycleService.java) libera la reserva (`ServerAllocator.release`) y descarta el grupo: el ticket sigue disponible para el siguiente ciclo. El cierre usa [`release-partida.lua`](../src/main/resources/redis/release-partida.lua), idempotente por diseño (borra relaciones y marca `mm:partida:{partidaId}:terminada`). La secuencia completa del ciclo está en [flujos.md](flujos.md#9-persistencia-en-redis).

## 7. Resiliencia de clientes HTTP

[`ProgressClient`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/progress/ProgressClient.java) y [`OrchestratorHttp`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/orchestrator/OrchestratorHttp.java) comparten una política de reintentos con **backoff exponencial** (×2) parametrizada en `matchmaking.clients.*` ([`application.yml`](../src/main/resources/application.yml): `max-attempts: 3`, `initial-backoff-ms: 100`), con timeouts de conexión/lectura propios (`progress.connect-timeout-ms`, `orchestrator.connect-timeout-ms`, etc.):

- **Progreso (ratings):** cada fallo de red o error 5xx se reintenta con backoff; si se agotan los intentos, lanza `RatingUnavailableException`. Un `404` (jugador desconocido) **no** se reintenta: devuelve el rating por defecto (`matchmaking.rating.default`, `1000`).
- **Orquestador (servidores):** mismo esquema; `503` se traduce directamente a `NoServerAvailableException` (no se reintenta), el resto de errores se reintentan hasta agotar.
- **Degradación ante Progreso caído:** en el ciclo, los tickets cuyo rating no se puede obtener se **omite** en ese ciclo (`RunCycleService` captura `RatingUnavailableException`); el emparejamiento y las partidas continúan sin rating. En `ARCADE` el rating ni siquiera se consulta (ver [flujos.md](flujos.md#3-ciclo-de-emparejamiento)).
- **Caché como red de seguridad:** [`CachedRatingProvider`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/progress/CachedRatingProvider.java) (`@Primary`) sirve el último valor conocido si el decorado falla y una vez expirado el TTL, métricas `matchmaking.ratings.cache.hit/miss`.

---

Documentos relacionados de esta carpeta: [`flujos.md`](flujos.md) (ciclo de emparejamiento y persistencia), [`despliegue.md`](despliegue.md) (Compose y perfiles), [`configuracion.md`](configuracion.md) (claves y timeouts), [`pruebas.md`](pruebas.md) (suites que ejecutan las reglas de arquitectura), [`ci-cd.md`](ci-cd.md) (CI y publicación de la imagen) y [`api.md`](api.md) (contrato HTTP).
