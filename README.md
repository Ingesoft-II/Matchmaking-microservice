# Matchmaking-microservice

Microservicio de emparejamiento de **Killer Protocol** (shooter competitivo 5 vs 5). Recibe grupos de hasta cinco jugadores, los encola como tickets y forma partidas de diez jugadores en dos equipos de cinco. Ejecuta un ciclo de emparejamiento cada dos segundos: expira tickets vencidos, asigna rating (solo `RANKED`), agrupa por región de forma voraz, pide un servidor al orquestador, crea la partida, la confirma de forma atómica y publica el evento `partida.creada`.

Java 21 · Spring Boot 3.5 · Sub-arquitectura **hexagonal** (puertos y adaptadores), verificada con ArchUnit. Tres perfiles de ejecución: memoria (por defecto), `demo` (servidores simulados) y `compose` (Redis + RabbitMQ reales).

## Requisitos

- Java 21 (el proyecto compila con `--release 21`; se recomienda JDK 21)
- Maven (envuelto por `mvnw` / `mvnw.cmd`)
- Docker (solo para el perfil `compose` y las pruebas `-Pintegration`)

## Ejecutar

```bash
mvnw.cmd verify                          # compila y ejecuta todas las pruebas (JUnit 5 + AssertJ + ArchUnit)
mvnw.cmd spring-boot:run                 # perfil por defecto: todo en memoria, sin infraestructura
mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=demo    # con servidores simulados (Progreso :9091, Orquestador :9092)
mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=compose # Redis + RabbitMQ reales (requiere infraestructura)
mvnw.cmd verify -Pintegration            # pruebas de integración con Testcontainers (requiere Docker)
```

En Linux/macOS usa `./mvnw` en lugar de `mvnw.cmd`.

- Servicio: `http://localhost:8082`
- API interactiva (Springdoc): `http://localhost:8082/swagger-ui.html`
- Contrato OpenAPI: `http://localhost:8082/openapi.yaml` (también en el repositorio)
- Salud: `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness`
- Métricas Prometheus: `/actuator/prometheus`

Las operaciones de matchmaking exigen la cabecera `X-Player-Id` (la inyecta el API Gateway tras validar el JWT; el servicio no autentica por sí mismo). El ciclo manual vive en `/internal/v1/matchmaking/cycle` y requiere `X-Internal-Token` (variable `INTERNAL_TOKEN`).

## Perfiles

| Perfil | Almacén | Broker | Rating | Servidores | Uso |
|---|---|---|---|---|---|
| defecto (sin perfil) | `InMemoryMatchmakingStore` | `InMemoryBrokerClient` | `InMemoryRatingProvider` (+ `CachedRatingProvider` y `MeteredRatingProvider`) | `InMemoryServerAllocator` | Desarrollo y pruebas sin infraestructura |
| `demo` | `InMemoryMatchmakingStore` | `InMemoryBrokerClient` | `ProgressClient` contra `StubServers` | `OrchestratorHttp` contra `StubServers` | Demostración del flujo completo sin Docker (`StubServers` levanta en `:9091`/`:9092`) |
| `compose` | `RedisStore` (Redis real, scripts Lua) | `RabbitBrokerClient` + `PartidaFinalizadaListener` | `ProgressClient` contra Progreso real | `OrchestratorHttp` contra game-sim real | Plataforma (`Platform/compose`, imágenes GHCR) |

Banderas: `matchmaking.events.broker=memory|rabbit`, `matchmaking.cycle.full=true|false` (con `true` se activan expiración por `maxWaitSec` y asignación de rating en el ciclo).

## API

Prefijo `/api/v1/matchmaking`. Identidad por cabecera `X-Player-Id`; sin ella → 401 problem+json.

| Método | Ruta | Caso de uso | Respuesta |
|---|---|---|---|
| `POST` | `/tickets` | `FindMatchUseCase` — encola un grupo de 1 a 5 jugadores | 202 + `TicketResponse` |
| `GET` | `/tickets/{ticketId}` | `GetTicketUseCase` — consulta el estado del ticket | 200 + `TicketResponse` (con `partidaId` y `server` si está `MATCHED`) |
| `DELETE` | `/tickets/{ticketId}` | `CancelUseCase` — cancela un ticket que sigue en `WAITING` | 204 |
| `GET` | `/players/me/active-match` | `ReconnectUseCase` — partida activa del solicitante (RF_10) | 200 + `PartidaResponse` (404 si no existe) |

`POST /tickets` acepta (requiere `Content-Type: application/json`; `members` **debe incluir** al jugador de `X-Player-Id`; cualquier otro campo de identidad del cuerpo, p. ej. `playerId`, se ignora — RNF_02):

```json
{
  "members": ["p-1", "p-2"],
  "mode": "RANKED",
  "region": "sa-east",
  "latencyMs": 38
}
```

Errores (`ApiExceptionHandler`, RFC 7807 `application/problem+json` con `type/title/status/detail/instance/traceId` y `errors[]` solo en 400): validación → 400 · sin identidad → 401 · ticket ajeno o solicitante fuera de `members` → 403 · ticket o partida inexistente → 404 · transición inválida, jugador ocupado o conflicto de versión → 409.

### Probar el flujo completo manualmente

1. Levanta el servicio con el perfil `demo`: `mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=demo`
2. Encola diez tickets (el ciclo también corre solo cada 2 s):

```bash
for i in $(seq 1 10); do
  curl -s -X POST http://localhost:8082/api/v1/matchmaking/tickets \
    -H "Content-Type: application/json" -H "X-Player-Id: p-$i" \
    -d "{\"members\":[\"p-$i\"],\"mode\":\"ARCADE\",\"region\":\"sa-east\",\"latencyMs\":38}"
done
curl -s -X POST http://localhost:8082/internal/v1/matchmaking/cycle -H "X-Internal-Token: dev-internal-token"
```

3. Los diez tickets pasan a `MATCHED` con el mismo `partidaId` y se publica `partida.creada` en el broker en memoria (perfil `demo`/defecto). Consulta el estado de cualquiera con `GET /api/v1/matchmaking/tickets/{ticketId}`.

> En el perfil por defecto (sin `demo`), el rating lo entrega `InMemoryRatingProvider` (1000 por defecto, configurable en `matchmaking.rating.default`) y el servidor es simulado (`memory://…`).

## Estructura

La dependencia sigue `adapter → application → domain`, y se verifica automáticamente con ArchUnit (`HexagonalArchitectureTest`).

```text
src/main/java/com/killerprotocol/matchmaking/
├── domain/                        # Núcleo de negocio, sin Spring
│   ├── model/                     # Ticket, Party, Partida, Team, GameMode, IDs (records)
│   ├── state/                     # State: TicketState + Waiting, Matched, Cancelled, Expired
│   ├── policy/                    # Strategy: RatingPolicy + Ranked/ArcadePolicy; fábricas
│   ├── builder/                   # Builder: PartidaBuilder + builders concretos + fábrica
│   └── exception/                 # Excepciones de dominio (TransicionInvalida, JugadorOcupado, …)
├── application/
│   ├── port/in/                   # FindMatch, GetTicket, Cancel, Reconnect, RunCycle, FinishPartida
│   ├── port/out/                  # MatchmakingStore, ServerAllocator, EventPublisher, RatingProvider,
│   │                              #   CycleMetricsCollector, StoreHealth
│   ├── service/                   # Servicios de aplicación + MatchBuilder (agrupamiento voraz §9.5)
│   └── event/                     # PartidaCreadaEvent, TicketCanceladoEvent, TicketExpiradoEvent
├── adapter/
│   ├── in/web/                    # MatchmakingController, InternalCycleController, HealthController,
│   │                              #   ApiExceptionHandler, filtros (PlayerIdentity, InternalToken, RequestId), dto/
│   ├── in/scheduler/              # CycleScheduler (@Scheduled cada 2 s, @SchedulerLock)
│   ├── in/messaging/              # PartidaFinalizadaListener (cola + DLQ, idempotente por eventId)
│   ├── out/memory/                # InMemoryMatchmakingStore, InMemoryServerAllocator, InMemoryEventPublisher
│   ├── out/redis/                 # RedisStore (Adapter), RedisClient (Adaptee), InMemoryRedisClient,
│   │                              #   SpringRedisClient, RedisScripts (commit-match / release-partida Lua)
│   ├── out/broker/                # BrokerClient, InMemoryBrokerClient, RabbitBrokerClient, BrokerPublisher
│   ├── out/rabbit/                # (config de topología en config/RabbitMessagingConfig)
│   ├── out/orchestrator/          # OrchestratorHttp (allocate/release con X-Internal-Token)
│   ├── out/progress/              # ProgressClient, CachedRatingProvider, MeteredRatingProvider,
│   │                              #   InMemoryRatingProvider
│   ├── out/observability/         # MatchmakingMetrics (Micrometer)
│   └── out/health/                # StoreHealthIndicator (readiness)
├── config/                        # MatchmakingConfig (raíz de composición), MatchmakingProperties,
│                                  #   PropertiesConfig, SecurityConfig, RabbitMessagingConfig, ShedLockConfig
└── demo/                          # StubServers + DemoConfig (perfil demo; HttpServer del JDK)
```

## Patrones de diseño (tabla patrón → archivo)

Ruta base: `src/main/java/com/killerprotocol/matchmaking/`. Cada clase lleva un comentario Javadoc `Patrón: <nombre> — rol: <rol>`.

| Familia | Patrón | Rol | Archivo / clase |
|---|---|---|---|
| Creacional | Builder | Product | `domain/model/Partida.java` |
| | | Builder (interfaz) | `domain/builder/PartidaBuilder.java` |
| | | Concrete Builders | `domain/builder/PartidaClasificatoriaBuilder.java`, `domain/builder/PartidaArcadeBuilder.java` |
| | | Director / Client | `application/service/RunCycleService.java` |
| Creacional | Factory Method | Creator (interfaz) | `domain/policy/RatingPolicyFactory.java` |
| | | ConcreteCreators | `domain/policy/ConfigRatingPolicyFactory.java`, `domain/policy/FixedRatingPolicyFactory.java` |
| | | Product / ConcreteProducts | `domain/policy/RatingPolicy.java`, `RankedPolicy.java`, `ArcadePolicy.java` |
| | | Client | `application/service/RunCycleService.java` |
| Estructural | Adapter | Target | `application/port/out/MatchmakingStore.java` |
| | | Adapter | `adapter/out/redis/RedisStore.java` (y `adapter/out/memory/InMemoryMatchmakingStore.java` en memoria) |
| | | Adaptee | `adapter/out/redis/RedisClient.java` (+ `InMemoryRedisClient.java`, `SpringRedisClient.java`) |
| | | Client | `application/service/FindMatchService.java`, `CancelService.java`, `ReconnectService.java`, `RunCycleService.java` |
| Estructural | Decorator | Component | `application/port/out/RatingProvider.java` |
| | | ConcreteComponent | `adapter/out/progress/ProgressClient.java` (y `InMemoryRatingProvider.java`) |
| | | ConcreteDecorator | `adapter/out/progress/CachedRatingProvider.java` (último valor conocido), `adapter/out/progress/MeteredRatingProvider.java` (medición de llamadas, §23 escenario 3) |
| | | Client | `application/service/RunCycleService.java` |
| Comportamiento | Strategy | Strategy | `domain/policy/RatingPolicy.java` |
| | | Concrete Strategies | `domain/policy/RankedPolicy.java`, `domain/policy/ArcadePolicy.java` |
| | | Context | `application/service/RunCycleService.java` (elige la política por `GameMode` y la aplica `MatchBuilder`) |
| Comportamiento | State | Context | `domain/model/Ticket.java` |
| | | State | `domain/state/TicketState.java` |
| | | Concrete States | `domain/state/Waiting.java`, `Matched.java`, `Cancelled.java`, `Expired.java` |

## Configuración

`src/main/resources/application.yml` (base), `application-demo.yml` y `application-compose.yml` (perfiles). Las claves relevantes (todas bajo el prefijo `matchmaking.*`):

| Clave | Efecto |
|---|---|
| `matchmaking.internal-token` | Token esperado en `X-Internal-Token` para `/internal/**` (variable `INTERNAL_TOKEN`; si está vacía, toda llamada interna recibe 401) |
| `matchmaking.cycle-delay-ms` | Frecuencia del ciclo automático (por defecto 2000 ms) |
| `matchmaking.cycle.full` | Activa expiración por `maxWaitSec` y asignación de rating en el ciclo |
| `matchmaking.events.broker` | `memory` (por defecto) o `rabbit` (perfil compose) |
| `matchmaking.max-wait-sec.ranked/arcade` | Espera máxima antes de expirar un ticket |
| `matchmaking.maps.ranked/arcade` | Mapas elegidos por round-robin según el modo |
| `matchmaking.rating.default` | Rating por defecto cuando Progreso no conoce al jugador (1000) |
| `matchmaking.rating.cache-ttl-sec` | TTL de la caché de `CachedRatingProvider` (60 s) |
| `matchmaking.policy.ranked.base-gap` / `growth-per-sec` | Margen de rating: `|Δrating| ≤ baseGap + growth·espera` |
| `matchmaking.policy.arcade.max-latency-ms` | Latencia máxima para la compatibilidad arcade |
| `matchmaking.partida-ttl-hours` | TTL de las claves de partida en Redis (3 h) |
| `matchmaking.clients.max-attempts` / `initial-backoff-ms` | Reintentos con backoff exponencial de los clientes HTTP |
| `matchmaking.lock.*` | ShedLock del ciclo (solo compose): nombre y `lock-at-most-for` |

Secretos solo por variable de entorno (ver [`env.properties.example`](env.properties.example)): `INTERNAL_TOKEN`, `RABBITMQ_*`, `REDIS_*`, `PROGRESS_BASE_URL`, `ORCHESTRATOR_BASE_URL`, `PORT`.

### Configuración con `env.properties`

El servicio consume sus variables desde el archivo `env.properties` en la raíz del proyecto. Este archivo **no se versiona** (está en `.gitignore`) y se carga en los contenedores mediante `env_file` de Docker Compose.

```bash
# 1. Crear el archivo desde el ejemplo
cp env.properties.example env.properties

# 2. Editar con tus valores reales
#    - INTERNAL_TOKEN (obligatorio)
#    - RABBITMQ_USERNAME / RABBITMQ_PASSWORD (si usas RabbitMQ)
#    - SPRING_PROFILES_ACTIVE (compose o demo)

# 3. Levantar el stack
docker compose up -d
```

Si `env.properties` no existe, Docker Compose falla con un mensaje claro indicando que lo crees desde el ejemplo.

## Pruebas

`mvnw.cmd verify` ejecuta la suite completa (más de 210 pruebas: JUnit 5, AssertJ, Mockito y ArchUnit) y genera el reporte JaCoCo en `target/site/jacoco/index.html`. Las pruebas `*IT` (Testcontainers) se ejecutan con `-Pintegration` (requiere Docker).

- **Dominio**: `TicketTest`, `PartyTest`, `TicketStateTransitionsTest` (Prueba 1, todas las celdas de la tabla de transiciones), `RankedPolicyTest`, `ArcadePolicyTest`, `RatingPolicyFactoryTest` (Prueba 2 + una por fábrica).
- **Builders**: `PartidaClasificatoriaBuilderTest` (Prueba 3: 10 jugadores, 5+5, serpiente), `PartidaArcadeBuilderTest`.
- **Servicios**: `CancelServiceTest` (Prueba 9), `MatchmakingUseCasesTest`, `ReconnectServiceTest`, `MatchBuilderTest` (agrupamiento voraz).
- **Ciclo**: `RunCycleServiceRankedTest` (Prueba 4, RF_02), `RunCycleServiceArcadeTest` (Prueba 5, RF_04 con `verifyNoInteractions`), `RunCycleServiceOpenClosedTest` (Prueba 6, **Abierto/Cerrado** con `AlwaysCompatiblePolicy`), `RunCycleServiceTest` (incluye humo de carga de 2 000 tickets < 500 ms).
- **Almacén**: `MatchmakingStoreContractTest` y `RedisStoreContractTest` (Prueba 8, contrato genérico contra ambas implementaciones).
- **Decoradores y clientes**: `CachedRatingProviderTest` (Prueba 7), `MeteredRatingProviderTest` (escenario 3, §23), `InMemoryRatingProviderTest`, `ProgressClientTest`, `OrchestratorHttpTest`.
- **Eventos**: `BrokerPublisherContractTest` y `PartidaFinalizadaListenerContractTest` (fixtures de `src/test/resources/contract/`).
- **API**: `MatchmakingControllerWebTest` (`@WebMvcTest`), `MatchmakingApiIntegrationTest` (extremo a extremo), `PlayerIdentityFilterTest`, `ObservabilityTest` (X-Request-Id, readiness/liveness, `/actuator/prometheus`).
- **Demo**: `DemoSmokeTest` (10 tickets → ciclo → `MATCHED` + `partida.creada`; el ciclo sobrevive a Progreso caído).
- **Arquitectura**: `HexagonalArchitectureTest` (ArchUnit).
- **Integración** (`-Pintegration`): `RedisStoreIT` (dos hilos no emparejan el mismo ticket) y `RabbitBrokerClientIT` (Testcontainers).

## Despliegue con Docker

### Docker Compose con imagen versionada (recomendado)

El proyecto incluye [`docker-compose.yml`](docker-compose.yml) para levantar el stack completo (matchmaking + Redis + RabbitMQ) con un solo comando. Por defecto el microservicio **no se compila**: el compose consume la **imagen versionada publicada en GHCR** por [`.github/workflows/docker.yml`](.github/workflows/docker.yml).

```bash
# 1. Crear env.properties desde el ejemplo
cp env.properties.example env.properties
#    Edita el archivo con tus valores (INTERNAL_TOKEN es obligatorio)

# 2. Descargar la imagen versionada y levantar el stack (perfil compose)
docker compose pull && docker compose up -d

# 3. Verificar que el servicio esté saludable
curl http://localhost:8082/actuator/health/readiness

# 4. Ver logs en tiempo real
docker compose logs -f matchmaking

# 5. Detener el stack
docker compose down
```

**Versionar el despliegue** sin editar archivos: la etiqueta por defecto es la versión declarada en `pom.xml` (`0.0.1-SNAPSHOT`), configurable con `GHCR_TAG` en `env.properties` o en la shell. El workflow publica esa etiqueta en cada ejecución, así que subir la versión del POM basta para que el despliegue la recoja con `docker compose pull`.

| Etiqueta | Cuándo se publica | Uso |
|---|---|---|
| `0.0.1-SNAPSHOT` | siempre (versión del POM) | valor por defecto; se actualiza con cada push a `main` |
| `latest` | solo en `main` | última imagen publicada |
| `v0.8.0` | solo en tags git `v*` | release inmutable |
| `sha-<corto>` | siempre | commit concreto (inmutable) |

```bash
# Fijar una release o un commit concreto
GHCR_TAG=v0.8.0 docker compose pull && docker compose up -d
GHCR_TAG=sha-ab12cd3 docker compose pull && docker compose up -d

# Forzar la descarga aunque la etiqueta ya exista en el host
COMPOSE_PULL_POLICY=always docker compose up -d

# Consultar la imagen resuelta por el compose
docker compose config | findstr image     # Windows
docker compose config | grep image        # Linux/macOS
```

**Construir desde el código local** (en lugar de descargar la imagen):

```bash
docker compose up -d --build
```

**Modo demo** (un solo contenedor, sin infraestructura externa):

```bash
docker compose --profile demo up -d
```

> **Nota sobre la plataforma:** este compose levanta solo las dependencias autónomas del servicio (Redis y RabbitMQ) y el propio microservicio. La comunicación con los demás microservicios pasa por el **API Gateway** de la plataforma: configura `PROGRESS_BASE_URL` y `ORCHESTRATOR_BASE_URL` en `env.properties` apuntando al Gateway (o a los servicios en desarrollo local), no a contenedores de este compose.

### Imagen Docker

La imagen es multistage (`eclipse-temurin:21-jdk` → `eclipse-temurin:21-jre`), ejecuta como usuario sin privilegios (uid 1001), usa [`docker-entrypoint.sh`](docker-entrypoint.sh) para validar las variables obligatorias en runtime y tiene `HEALTHCHECK` contra `/actuator/health/readiness`. Ningún secreto se hornea en la imagen: las credenciales de build pasan por BuildKit secrets (`--secret id=maven_settings`) y las de runtime exclusivamente por entorno (`env_file`).

El workflow [`.github/workflows/docker.yml`](.github/workflows/docker.yml) resuelve la versión declarada en `pom.xml`, construye la imagen y la publica en `ghcr.io/ingesoft-ii/matchmaking-microservice` con las etiquetas `sha-<corto>`, `<versión-del-POM>` (la que consume el compose por defecto), `latest` (solo `main`) y la etiqueta git en los tags `v*`, usando el token automático del repositorio (`GITHUB_TOKEN`) para autenticarse en GHCR.

Al subir la versión del POM, la nueva etiqueta se publica sola: el compose la resuelve automáticamente al ejecutar `docker compose pull`.

**Verificar la imagen publicada:**

```bash
# Inspeccionar las capas de la imagen (debe mostrar usuario no root y sin secretos)
docker pull ghcr.io/ingesoft-ii/matchmaking-microservice:latest
docker history ghcr.io/ingesoft-ii/matchmaking-microservice:latest

# Verificar el usuario del contenedor
docker inspect ghcr.io/ingesoft-ii/matchmaking-microservice:latest --format '{{.Config.User}}'
# Salida esperada: app (uid 1001)

# Verificar que no hay variables de entorno con secretos
docker inspect ghcr.io/ingesoft-ii/matchmaking-microservice:latest --format '{{.Config.Env}}'
```

### Criterio B9: diez jugadores forman una partida

```bash
# Con el stack levantado (compose o demo):
for i in $(seq 1 10); do
  curl -s -X POST http://localhost:8082/api/v1/matchmaking/tickets \
    -H "Content-Type: application/json" -H "X-Player-Id: p-$i" \
    -d "{\"members\":[\"p-$i\"],\"mode\":\"ARCADE\",\"region\":\"sa-east\",\"latencyMs\":38}"
done
curl -s -X POST http://localhost:8082/internal/v1/matchmaking/cycle -H "X-Internal-Token: dev-internal-token"
# Los diez tickets quedan MATCHED con el mismo partidaId
# Consulta: GET /api/v1/matchmaking/tickets/{ticketId}
```

## Documentación adicional

- `docs/CAMBIOS_AL_CONTRATO.md`: divergencias entre el código y el **contrato común** (API, eventos, topología, datos, empaquetado); entrada para el PR en `Contracts` (hito B9).
- Documentación privada del equipo (carpeta `.env/`, ignorada por git): `.env/CAMBIOS_AL_DISENO.md`, `.env/P03-matchmaking.md` y `.env/01-CONTRATOS-COMUNES.md`.
- `postman/`: colección y entorno de Postman (rutas actuales del contrato; el ciclo interno requiere `X-Internal-Token`).
- `env.properties.example`: plantilla de configuración; cópiala como `env.properties` (ignorada por git) para ejecutar con Docker Compose.
- `docker-compose.yml`: stack completo (matchmaking + Redis + RabbitMQ); consume la imagen versionada de ghcr.io (`GHCR_IMAGE`:`GHCR_TAG`, por defecto la versión del POM) y permite construir en local con `--build`.
- `docker-entrypoint.sh`: entrypoint del contenedor; valida `INTERNAL_TOKEN` y arranca la aplicación.

## Contribuidores

- Oscar Leonardo Riveros Perez (https://github.com/ShryhakAkizuki)
- Jader Camilo Rodriguez Arboleda (https://github.com/JaderCamiloUNAL)
- Juan Luis Arteaga Mantovani (https://github.com/ioannis-rz)
- Daniel Oñate Hernandez (https://github.com/donateh)
