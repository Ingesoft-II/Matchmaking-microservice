# Matchmaking-microservice

Microservicio de emparejamiento de **Killer Protocol**: recibe grupos de hasta cinco
jugadores, forma partidas de diez en dos equipos de cinco y ejecuta un ciclo de
emparejamiento cada dos segundos.

**Java 21 · Spring Boot 3.5 · Sub-arquitectura hexagonal** (puertos y adaptadores).

## Requisitos previos

- **Java 21** (JDK 21; el proyecto compila con `--release 21`).
- **Maven** envuelto por [`mvnw`](mvnw) / [`mvnw.cmd`](mvnw.cmd) (no requiere instalación).
- **Docker** (solo para [`docker-compose.yml`](docker-compose.yml) y las pruebas de
  integración `-Pintegration`).

## Arranque rápido

### a) Memoria (sin infraestructura)

```bash
mvnw.cmd spring-boot:run        # Windows
./mvnw spring-boot:run          # Linux/macOS
```

### b) Demo (stub de Progreso y Orquestador)

```bash
mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=demo
```

### c) Docker Compose desde el código local

```bash
cp .env.example .env                         # PowerShell: Copy-Item .env.example .env
docker compose up --build
```

Esto inicia el backend, Redis y RabbitMQ. El cliente se ejecuta por separado y debe apuntar
a `http://localhost:8082`. Para instrucciones, configuración y verificación desde un clon
limpio, consulta [`docs/despliegue.md`](docs/despliegue.md).

## Puertos y credenciales de desarrollo

| Servicio | Puerto | Notas |
|---|---|---|
| Matchmaking | 8082 | `PORT` configurable |
| Redis | 6379 | solo compose |
| RabbitMQ AMQP / gestión | 5672 / 35672 | `guest`/`guest` en desarrollo |
| Stubs demo (Progreso/Orquestador) | 9091 / 9092 | perfil demo |

> **`INTERNAL_TOKEN` es obligatoria** para las rutas `/internal/**` (cabecera
> `X-Internal-Token`). Usa un valor de desarrollo; nunca un token de producción.

## Documentación

| Documento | Descripción |
|---|---|
| [`docs/arquitectura.md`](docs/arquitectura.md) | Vistas C4, reglas hexagonales y patrones de diseño |
| [`docs/api.md`](docs/api.md) | Referencia completa de endpoints, esquemas y errores |
| [`docs/flujos.md`](docs/flujos.md) | Ciclo de emparejamiento, eventos y escenarios de aceptación |
| [`docs/configuracion.md`](docs/configuracion.md) | Claves, perfiles, secretos y `env.properties` |
| [`docs/despliegue.md`](docs/despliegue.md) | Docker Compose, perfiles, imagen GHCR y operación |
| [`docs/ci-cd.md`](docs/ci-cd.md) | Workflows de GitHub Actions y publicación de la imagen |
| [`docs/contribucion.md`](docs/contribucion.md) | Flujo de contribución y documentación como código |

> Los documentos `docs/pruebas.md`, `docs/observabilidad.md`, `docs/adr/` y
> `docs/CHANGELOG.md` están planificados para este repositorio (prompts 08–09 del plan de
> documentación); se enlazarán aquí en cuanto se generen.

## API

Prefijo público `/api/v1/matchmaking`; el detalle (esquemas, ejemplos y errores) está en
[`docs/api.md`](docs/api.md).

| Método | Ruta | Auth |
|---|---|---|
| `POST` | `/api/v1/matchmaking/tickets` | `X-Player-Id` |
| `GET` | `/api/v1/matchmaking/tickets/{ticketId}` | `X-Player-Id` |
| `DELETE` | `/api/v1/matchmaking/tickets/{ticketId}` | `X-Player-Id` |
| `GET` | `/api/v1/matchmaking/players/me/active-match` | `X-Player-Id` |
| `GET` | `/api/v1/salud` | pública |
| `POST` | `/internal/v1/matchmaking/cycle` | `X-Internal-Token` |

## Estado del proyecto

- **Rama de trabajo:** `refactor`.
- **CI:** [`.github/workflows/ci.yml`](.github/workflows/ci.yml) — compilación, pruebas
  unitarias y reglas de arquitectura en cada push.
- **Imagen:** [`ghcr.io/ingesoft-ii/matchmaking-microservice`](https://ghcr.io/ingesoft-ii/matchmaking-microservice),
  publicada por [`.github/workflows/docker.yml`](.github/workflows/docker.yml).

## Contribuidores

- Oscar Leonardo Riveros Perez (https://github.com/ShryhakAkizuki)
- Jader Camilo Rodriguez Arboleda (https://github.com/JaderCamiloUNAL)
- Juan Luis Arteaga Mantovani (https://github.com/ioannis-rz)
- Daniel Oñate Hernandez (https://github.com/donateh)
