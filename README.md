# Matchmaking-microservice

Microservicio de emparejamiento de **Killer Protocol** (shooter competitivo 5 vs 5). Recibe grupos de hasta cinco jugadores, los encola como tickets y forma partidas de diez jugadores en dos equipos de cinco cada dos segundos. Ranked usa una política de rating (margen que crece con la espera); Arcade aplica un límite de latencia.

Java 21 · Spring Boot 3.5 · Sub-arquitectura **hexagonal** (puertos y adaptadores). No hay base de datos real ni infraestructura externa: todos los servicios (almacenamiento, orquestador, broker, rating) se resuelven con **adaptadores en memoria**.

## Ejecutar

```bash
./mvnw verify          # compila y ejecuta todas las pruebas (JUnit 5 + ArchUnit)
./mvnw spring-boot:run # arranca el servicio
```

En Windows usa `mvnw.cmd` en lugar de `./mvnw`.

- Servicio: `http://localhost:8082`
- API interactiva (Springdoc): `http://localhost:8082/swagger-ui.html`
- Contrato OpenAPI publicado por el backend: `http://localhost:8082/openapi.yaml`
- Salud: `/actuator/health` · Métricas Prometheus: `/actuator/prometheus`

Swagger UI carga el contrato `openapi.yaml` del repositorio. Las operaciones de matchmaking exigen la cabecera `X-Player-Id` (la inyecta el API Gateway tras validar el JWT; el servicio no autentica por sí mismo). El ciclo manual vive en `/internal/v1/matchmaking/cycle` y requiere `X-Internal-Token`.

## Ejecución con Docker Compose

### Requisitos previos

* Docker Engine y Docker Compose v2, o Podman con podman-compose.

No es necesario instalar Java, Maven ni PostgreSQL localmente, ya que la aplicación y la base de datos se ejecutan en contenedores.

### Configuración

Clonar el repositorio y acceder al directorio del proyecto:

```shell
git clone <repository-url>
cd Matchmaking-microservice
```

Crear un archivo .env en la raíz del proyecto:

```shell
DB_USER=matchmaking
DB_PASSWORD=cambiar_esta_contraseña
JWT_SECRET=secreto_al_menos_32_bytes
```

### Iniciar la aplicación

Construir la imagen de la API e iniciar todos los servicios:

``` shell 
docker compose up -d --build
```

Para verificar el estado de los contenedores o los registros de la API:

```shell 
docker compose ps
```

``` shell
docker compose logs -f api
```

### Acceso a la base de datos mediante Adminer

Abrir http://localhost:8081 e ingresar los siguientes datos:

``` shell
Sistema: PostgreSQL
Servidor: db
Usuario: valor de DB_USER en .env
Contraseña: valor de DB_PASSWORD en .env
Base de datos: prestamos
```

### Detener la aplicación

Para detener y eliminar los contenedores y la red de Compose:

``` shell
docker compose down
```

Para eliminar también el volumen de la base de datos:

``` shell
docker compose down -v
```

## API

Prefijo `/api/v1/matchmaking` (contrato `01` §5.2). Identidad por cabecera `X-Player-Id`; sin ella → 401 problem+json.

| Método | Ruta | Caso de uso | Respuesta |
|---|---|---|---|
| `POST` | `/tickets` | `FindMatchUseCase` — encola un grupo de 1 a 5 jugadores | 202 + `TicketResponse` |
| `GET` | `/tickets/{ticketId}` | `GetTicketUseCase` — consulta el estado del ticket | 200 + `TicketResponse` |
| `DELETE` | `/tickets/{ticketId}` | `CancelUseCase` — cancela un ticket que sigue en `WAITING` | 204 |
| `GET` | `/players/me/active-match` | `ReconnectUseCase` — partida activa del solicitante (RF_10) | 200 + `PartidaResponse` (404 si no existe) |

`POST /tickets` acepta (requiere el encabezado `Content-Type: application/json`; `members` debe incluir al jugador de `X-Player-Id`):

```json
{
  "members": ["p-1", "p-2"],
  "mode": "RANKED",
  "region": "sa-east",
  "latencyMs": 38
}
```

Errores (ver `ApiExceptionHandler`, formato RFC 7807 `application/problem+json` con `type/title/status/detail/instance/traceId` y `errors[]` solo en 400): validación → 400 · sin identidad → 401 · ticket ajeno → 403 · ticket o partida inexistente → 404 · transición inválida o conflicto de versión (p. ej. cancelar un ticket ya emparejado) → 409.

El ciclo de emparejamiento también se ejecuta automáticamente cada 2 segundos (`CycleScheduler`). Para probarlo manualmente: `POST /internal/v1/matchmaking/cycle` con la cabecera `X-Internal-Token` (valor de `matchmaking.internal-token` / variable `INTERNAL_TOKEN`). Para formar una partida, encola tickets cuyos grupos sumen **exactamente diez jugadores** y compartan modo y región; el ciclo devuelve las partidas creadas, con dos equipos de cinco y una dirección de servidor simulada (`memory://…`). Los partidos Ranked reciben el rating que entrega el adaptador de ratings en memoria (1000 por jugador, configurable en `application.yml`).

## Estructura

La dependencia sigue `adapter → application → domain`, y se verifica automáticamente con ArchUnit (`HexagonalArchitectureTest`).

```text
src/main/java/com/killerprotocol/matchmaking/
├── domain/                  # Núcleo de negocio, sin Spring
│   ├── model/               # Ticket, Party, Partida, Team, GameMode, IDs (records)
│   ├── state/               # State: TicketState + Waiting, Matched, Cancelled, Expired
│   ├── policy/              # Strategy: RatingPolicy + Ranked/ArcadePolicy; factories
│   ├── builder/             # Builder: PartidaBuilder + Ranked/ArcadePartidaBuilder; PartidaBuilderFactory
│   └── exception/           # TransicionInvalida, AccesoDenegado, TicketNoEncontrado, TicketConflict, PartidaNoActiva
├── application/
│   ├── port/in/             # Puertos de entrada: FindMatch, GetTicket, Cancel, Reconnect, RunCycle UseCase
│   ├── port/out/            # Puertos de salida: MatchmakingStore, ServerAllocator, EventPublisher, RatingProvider
│   └── service/             # Servicios de aplicación + MatchBuilder (búsqueda con backtracking 5 vs 5)
├── adapter/
│   ├── in/web/              # MatchmakingController, InternalCycleController, ApiExceptionHandler,
│   │                        # dto/ (CreateTicketRequest, TicketResponse, PartidaResponse, ServerResponse,
│   │                        # PlayerRatingResponse, ProblemError), filtros: PlayerIdentityFilter,
│   │                        # InternalTokenFilter, RequestIdFilter
│   ├── in/scheduler/        # CycleScheduler (@Scheduled cada 2 s)
│   ├── out/memory/          # Adapter: InMemoryMatchmakingStore, InMemoryServerAllocator, InMemoryEventPublisher
│   └── out/progress/        # Adapter: InMemoryRatingProvider + Decorator CachedRatingProvider (caché con TTL)
└── config/                  # MatchmakingConfig: raíz de composición (beans del núcleo); SecurityConfig
```

## Patrones de diseño

Ruta base de los archivos: `src/main/java/com/killerprotocol/matchmaking/`.

| Patrón | Archivo y clase (rol) |
|---|---|
| Strategy | `domain/policy/RatingPolicy.java` (estrategia), `RankedPolicy.java` y `ArcadePolicy.java` (implementaciones); contexto: `application/service/MatchBuilder.java`, que invoca `canMatch` al armar el grupo (llamado por `RunCycleService`) |
| State | `domain/model/Ticket.java` (contexto), `domain/state/TicketState.java` (estado abstracto), `Waiting.java`, `Matched.java`, `Cancelled.java` y `Expired.java` (estados concretos) |
| Factory Method | `domain/policy/RatingPolicyCreator.java` + `ConfiguredRatingPolicyFactory.java` (crean `RatingPolicy`); `domain/builder/PartidaBuilderFactory.java` + `DefaultPartidaBuilderFactory.java` (crean `PartidaBuilder` por modo) |
| Builder | `domain/builder/PartidaBuilder.java` (interfaz), `RankedPartidaBuilder.java` y `ArcadePartidaBuilder.java` (builders por etapas); director: `application/service/RunCycleService.java` |
| Adapter | Puerto `application/port/out/MatchmakingStore.java` → adaptador `adapter/out/memory/InMemoryMatchmakingStore.java`; igual para `ServerAllocator` → `InMemoryServerAllocator` y `EventPublisher` → `InMemoryEventPublisher` |
| Decorator | Componente `application/port/out/RatingProvider.java`; `adapter/out/progress/CachedRatingProvider.java` (caché con TTL y último valor conocido si el proveedor falla) decorando `InMemoryRatingProvider.java` |

## Configuración

Todo lo relevante vive en `src/main/resources/application.yml` (cambia sin recompilar):

| Clave | Efecto |
|---|---|
| `matchmaking.internal-token` | Token esperado en `X-Internal-Token` para `/internal/**` (variable `INTERNAL_TOKEN`; si está vacía, toda llamada interna recibe 401) |
| `matchmaking.cycle-delay-ms` | Frecuencia del ciclo automático (por defecto 2000 ms) |
| `matchmaking.maps.ranked` / `matchmaking.maps.arcade` | Mapas elegidos por round-robin según el modo |
| `matchmaking.rating.default` | Rating que entrega `InMemoryRatingProvider` (por defecto 1000) |
| `matchmaking.rating.cache-ttl-sec` | TTL de la caché de `CachedRatingProvider` (por defecto 60 s) |
| `matchmaking.policy.ranked.base-gap` / `growth-per-sec` | Margen de rating: `|Δrating| ≤ baseGap + growth·espera` |
| `matchmaking.policy.arcade.max-latency-ms` | Latencia máxima para la compatibilidad arcade |

## Pruebas

`./mvnw verify` ejecuta más de 60 pruebas (JUnit 5, AssertJ y ArchUnit) y genera el reporte HTML de JaCoCo:

- **Dominio**: `TicketTest`, `PartyTest`, `TicketStateTransitionsTest` (tabla completa de estados y transiciones inválidas), `RankedPolicyTest`, `ArcadePolicyTest`, `RatingPolicyFactoryTest`.
- **Ciclo de emparejamiento**: `RunCycleServiceTest` — arma 5 vs 5 con diez jugadores, no crea partida con menos de diez, y demuestra el **principio Abierto/Cerrado**: registra una estrategia nueva (`seasonalPolicy`) sin modificar `RunCycleService`.
- **Servicios**: `MatchBuilderTest` (reparto 5 vs 5) y `ReconnectServiceTest` (partida activa por jugador).
- **Adaptadores**: `CachedRatingProviderTest` (caché, expiración y tolerancia a fallo) e `InMemoryRatingProviderTest`.
- **API (F2)**: `MatchmakingControllerWebTest` (`@WebMvcTest` con la cadena de seguridad real: 202/204/400/401/403/404/409 en `application/problem+json`) y `MatchmakingApiIntegrationTest` (`@SpringBootTest` de extremo a extremo: identidad, validación, ciclo interno con `X-Internal-Token`).
- **Arquitectura**: `HexagonalArchitectureTest` (ArchUnit) garantiza que `domain` y `application` no dependen de `adapter` ni de Spring, que `adapter/in` no depende de `adapter/out`, que los servicios del núcleo no llevan anotaciones de Spring y que no existen tipos de autenticación propia.
- El reporte se genera en `target/site/jacoco/index.html`

## Contribuidores

- Oscar Leonardo Riveros Perez (https://github.com/ShryhakAkizuki)
- Jader Camilo Rodriguez Arboleda (https://github.com/JaderCamiloUNAL)
- Juan Luis Arteaga Mantovani (https://github.com/ioannis-rz)
- Daniel Oñate Hernandez (https://github.com/donateh)
