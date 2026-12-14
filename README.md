# Killer Protocol — Matchmaking

[![CI](https://github.com/Ingesoft-II/Matchmaking-microservice/actions/workflows/ci.yml/badge.svg)](https://github.com/Ingesoft-II/Matchmaking-microservice/actions/workflows/ci.yml)

## Producto

Killer Protocol es un videojuego multijugador cuyo flujo principal permite autenticar a
un jugador, verificar su cuenta por correo y encontrar una partida rápida. Este repositorio
contiene el microservicio **Matchmaking**: recibe tickets de jugadores o grupos, los pone
en cola, forma partidas de diez jugadores en dos equipos de cinco y publica eventos de
partida. La API está construida con Java 21 y Spring Boot, siguiendo una arquitectura
hexagonal.

El servicio de matchmaking no implementa el inicio de sesión ni el envío del código de
verificación. Esos flujos pertenecen a Accounts. El cliente consume las API del sistema a
través del Gateway.

### Repositorios del sistema

- [Organización Ingesoft-II](https://github.com/Ingesoft-II)
- [Accounts-microservice](https://github.com/Ingesoft-II/Accounts-microservice)
- [Gateway](https://github.com/Ingesoft-II/Gateway)
- [Matchmaking-microservice (este repositorio)](https://github.com/Ingesoft-II/Matchmaking-microservice)
- [Client](https://github.com/Ingesoft-II/Client)

## Historias del producto

| ID | Historia | Estado | Servicio principal |
|---|---|---|---|
| RF_01 | Iniciar sesión con Google | Implementada | Accounts |
| RF_02 | Recibir un código de verificación por correo | Implementada | Accounts |
| RF_03 | Entrar a la cola de partidas rápidas | Implementada | Matchmaking |
| RF_04 | Emparejar diez jugadores en una partida 5v5 | Implementada | Matchmaking |
| RF_05 | Actualizar el rating | Pendiente | Progreso |
| RF_06 | Comprar ítems | Pendiente | Tienda/Client |
| RF_07 | Equipar ítems | Pendiente | Inventario/Client |
| RF_08 | Consultar el historial de partidas | Pendiente | Historial |
| RF_09 | Reconectarse a una partida | Pendiente | Matchmaking/Client |
| RF_10 | Reportar a un jugador | Pendiente | Reports |

### Relación entre historias y pruebas

Esta tabla relaciona las historias terminadas con pruebas ubicadas en los repositorios
correspondientes. Las rutas de Accounts deben contrastarse con el nombre definitivo de las
pruebas de ese repositorio antes de la entrega.

| Historia | Prueba automatizada | Qué comprueba |
|---|---|---|
| RF_01 — Login con Google | Accounts-microservice: pruebas de autenticación Google | Flujo de autenticación y emisión de credenciales |
| RF_02 — Código por correo | Accounts-microservice: pruebas de verificación/2FA por correo | Solicitud y validación del código |
| RF_03 — Cola rápida | [`MatchmakingApiIntegrationTest.postTicketsConIdentidadDevuelve202`](src/test/java/com/killerprotocol/matchmaking/integration/MatchmakingApiIntegrationTest.java) | Un jugador autenticado puede crear un ticket de cola |
| RF_04 — Emparejamiento 5v5 | [`PartidaArcadeBuilderTest.reparteEnOrdenDeLlegada`](src/test/java/com/killerprotocol/matchmaking/domain/builder/PartidaArcadeBuilderTest.java) y [`MatchmakingEndToEndTest.diezTicketsPorHttpFormanUnaPartidaYPublicanPartidaCreada`](src/test/java/com/killerprotocol/matchmaking/integration/MatchmakingEndToEndTest.java) | El builder reparte diez jugadores en equipos de cinco; la prueba end-to-end comprueba diez tickets emparejados en la misma partida |

Además, [`MatchmakingApiIntegrationTest.postTicketsConSolicitanteFueraDeMembersDevuelve403ProblemJson`](src/test/java/com/killerprotocol/matchmaking/integration/MatchmakingApiIntegrationTest.java)
comprueba que el servidor responde `403` cuando la identidad solicitante no pertenece al
grupo enviado. Las pruebas verifican identidad y autorización del jugador; no representan
dos roles de usuario distintos.

## Capturas del flujo principal

Agregar aquí capturas tomadas del cliente que muestren, en orden, el login con Google, la
verificación por correo, la entrada a la cola y la partida encontrada 5v5. Las capturas no
están incluidas todavía en este repositorio. Guárdalas, por ejemplo, en `docs/capturas/` y
añade cada imagen con Markdown cuando estén disponibles. No incluyas tokens, códigos
reales, correos personales ni otros secretos.

## Arquitectura y contenedores

El diagrama muestra el flujo del cliente y el stack local de este repositorio. Redis es el
almacén persistente utilizado por Matchmaking; RabbitMQ es el broker de eventos, no una
base de datos. Accounts y el Gateway se ejecutan desde sus propios repositorios.

```mermaid
flowchart LR
    C[Cliente web] --> G[API Gateway]
    G --> A[Accounts microservice]
    G --> M[Matchmaking microservice]
    M --> R[(Redis<br/>tickets y estado)]
    M --> Q[RabbitMQ<br/>eventos de partida]
    M -. consultas de rating .-> P[Progreso externo]
    M -. asignación de servidor .-> O[Orquestador externo]
```

El [`docker-compose.yml`](docker-compose.yml) de este repositorio levanta Matchmaking,
Redis y RabbitMQ. No levanta el cliente, el Gateway ni Accounts; estos componentes se
ejecutan según las instrucciones de sus repositorios. Consulta [docs/arquitectura.md](docs/arquitectura.md)
para la vista de arquitectura y [docs/despliegue.md](docs/despliegue.md) para los detalles
del stack Docker.

## Ejecución local con Docker Compose

### Requisitos

- Docker Desktop instalado y en ejecución.
- Git para clonar el repositorio.

### Arranque desde un clon

En PowerShell, desde la carpeta del repositorio:

```powershell
Copy-Item .env.example .env
docker compose up --build
```

El primer arranque descarga las imágenes base y compila el backend. Cuando los servicios
estén iniciados, en otra terminal comprueba el estado y la disponibilidad:

```powershell
docker compose ps
Invoke-WebRequest http://localhost:8082/actuator/health/readiness
```

Para revisar logs o detener los contenedores:

```powershell
docker compose logs -f
docker compose down
```

El comando `down` conserva los volúmenes persistentes. El archivo `.env` es local y está
ignorado por Git; `.env.example` contiene valores de desarrollo para reproducir el arranque.

## Pruebas

Se requiere Java 21. En Windows, desde PowerShell:

```powershell
.\mvnw.cmd verify
```

En Linux o macOS:

```bash
./mvnw verify
```

`verify` ejecuta las pruebas unitarias, web y de arquitectura que forman parte del ciclo
estándar de Maven. Para habilitar también las pruebas de integración `*IT` basadas en
Testcontainers, inicia Docker Desktop y ejecuta:

```powershell
.\mvnw.cmd verify -Pintegration
```

En Linux/macOS:

```bash
./mvnw verify -Pintegration
```

El reporte JaCoCo se genera en `target/site/jacoco/index.html` después de ejecutar las
pruebas. El workflow de CI corre `./mvnw -B -ntp verify` en pull requests y pushes a `main`;
su definición está en [`.github/workflows/ci.yml`](.github/workflows/ci.yml).

## Variables de entorno

La plantilla completa y la explicación de las variables están en [`.env.example`](.env.example)
y [docs/configuracion.md](docs/configuracion.md). Variables principales para Compose:

| Variable | Propósito | Ejemplo local |
|---|---|---|
| `PORT` | Puerto HTTP del backend | `8082` |
| `INTERNAL_TOKEN` | Token local para endpoints internos | valor de desarrollo del `.env.example` |
| `SPRING_PROFILES_ACTIVE` | Perfil Spring con Redis y RabbitMQ | `compose` |
| `REDIS_HOST`, `REDIS_PORT` | Conexión al almacén Redis | `redis`, `6379` |
| `RABBITMQ_HOST`, `RABBITMQ_PORT` | Conexión al broker RabbitMQ | `rabbitmq`, `5672` |
| `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD` | Credenciales de desarrollo del broker | `guest`, `guest` |
| `PROGRESS_BASE_URL` | URL del servicio externo de rating | `http://localhost:9091` |
| `ORCHESTRATOR_BASE_URL` | URL del servicio externo de asignación | `http://localhost:9092` |

Los valores de ejemplo son para desarrollo local. No subas el `.env` ni uses sus valores
de ejemplo en un entorno de producción.

## API y documentación adicional

La API base usa el prefijo `/api/v1/matchmaking`. El contrato OpenAPI está en
[`openapi.yaml`](openapi.yaml); los endpoints y ejemplos están en [docs/api.md](docs/api.md).

| Método | Ruta | Uso |
|---|---|---|
| `POST` | `/api/v1/matchmaking/tickets` | Encolar un jugador o grupo |
| `GET` | `/api/v1/matchmaking/tickets/{ticketId}` | Consultar estado del ticket |
| `DELETE` | `/api/v1/matchmaking/tickets/{ticketId}` | Cancelar un ticket en espera |
| `GET` | `/api/v1/matchmaking/players/me/active-match` | Consultar partida activa |
| `GET` | `/actuator/health/readiness` | Verificar disponibilidad del servicio |
