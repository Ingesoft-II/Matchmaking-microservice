| Fuente | Qué aporta |
|---|---|
| [`src/main/resources/application.yml`](../src/main/resources/application.yml) | Claves base y defaults del servicio |
| [`src/main/resources/application-compose.yml`](../src/main/resources/application-compose.yml) | Perfil `compose` (infraestructura real) |
| [`src/main/resources/application-demo.yml`](../src/main/resources/application-demo.yml) | Perfil `demo` (todo en memoria) |
| [`MatchmakingProperties.java`](../src/main/java/com/killerprotocol/matchmaking/config/MatchmakingProperties.java) | Contrato de bindings y defaults declarados con `@DefaultValue` |
| [`PropertiesConfig.java`](../src/main/java/com/killerprotocol/matchmaking/config/PropertiesConfig.java) | Binding manual de `matchmaking` y `security` |
| [`SecurityProperties.java`](../src/main/java/com/killerprotocol/matchmaking/config/SecurityProperties.java) | Claves `security.cors.*` |
| [`env.properties.example`](../env.properties.example) | Plantilla de variables de entorno |
| [`docker-compose.yml`](../docker-compose.yml) | Variables consumidas por Compose y sus defaults |

## 1. Jerarquía de configuración

El servicio sigue el mecanismo estándar de Spring Boot. En orden creciente de
precedencia:

```mermaid
flowchart TD
    A["application.yml<br/>claves base y defaults"] --> B["application-<perfil>.yml<br/>compose / demo"]
    B --> C["Variables de entorno<br/>env.properties en Docker"]
    C --> D["Valor efectivo en runtime"]
```

1. **[`application.yml`](../src/main/resources/application.yml)** define las claves base y
   sus defaults (`matchmaking.*`, `progress.*`, `orchestrator.*`, `management.*`,
   `security.cors.*`).
2. **[`application-<perfil>.yml`](../src/main/resources/application-compose.yml)** se activa
   con `SPRING_PROFILES_ACTIVE` y sobreescribe sólo lo que necesita el perfil. Los dos
   perfiles existentes son `compose` y `demo`.
3. **Variables de entorno.** En Docker, [`docker-compose.yml`](../docker-compose.yml)
   inyecta el fichero `env.properties` mediante `env_file`, y Spring las resuelve al
   evaluar las plantillas `${VAR:default}` de los YAML.

### Cómo resuelve Spring `${VAR:default}`

Cada valor de [`application.yml`](../src/main/resources/application.yml) puede escribirse
como plantilla `${VAR:default}`: Spring busca la variable `VAR` en el `Environment`
(incluidas las variables de entorno del proceso) y, si no existe, usa el texto tras los
dos puntos. Ejemplos reales del repositorio:

| Plantilla en YAML | Variable | Default si no se define |
|---|---|---|
| `${PORT:8082}` ([`application.yml`](../src/main/resources/application.yml)) | `PORT` | `8082` |
| `${INTERNAL_TOKEN:}` ([`application.yml`](../src/main/resources/application.yml)) | `INTERNAL_TOKEN` | cadena vacía |
| `${MATCHMAKING_EVENTS_BROKER:memory}` ([`application.yml`](../src/main/resources/application.yml)) | `MATCHMAKING_EVENTS_BROKER` | `memory` |
| `${REDIS_HOST:localhost}` ([`application-compose.yml`](../src/main/resources/application-compose.yml)) | `REDIS_HOST` | `localhost` |
| `${PROGRESS_BASE_URL:http://localhost:9091}` ([`application-compose.yml`](../src/main/resources/application-compose.yml)) | `PROGRESS_BASE_URL` | `http://localhost:9091` |

Además de las plantillas, los bindings declarados en
[`MatchmakingProperties.java`](../src/main/java/com/killerprotocol/matchmaking/config/MatchmakingProperties.java)
usan `@DefaultValue`: si la clave **no aparece** en ningún YAML ni como variable de
entorno (`MATCHMAKING_MAX_WAIT_SEC_RANKED`, en notación *relaxed binding*), se aplica el
default anotado en Java. [`PropertiesConfig.java`](../src/main/java/com/killerprotocol/matchmaking/config/PropertiesConfig.java)
repite esos mismos defaults en el `orElseGet` del `Binder`, de modo que el contrato es
idéntico aunque el binding falle.

> **Efecto práctico:** una variable de entorno tiene siempre la última palabra. Un
> `matchmaking.*` fijado a fuego en un YAML se puede anular por entorno sin reconstruir
> la imagen.

## 2. Variables de entorno

Tabla completa. «Obligatoria» indica si el arranque o el despliegue fallan sin ella.

| Variable | Obligatoria | Default | Descripción |
|---|---|---|---|
| `PORT` | No | `8082` | Puerto HTTP del servicio. Lo usa [`application.yml`](../src/main/resources/application.yml) (`server.port`), [`Dockerfile`](../Dockerfile) (`ARG`/`ENV PORT`, `EXPOSE`, `HEALTHCHECK`) y el mapeo de puertos de [`docker-compose.yml`](../docker-compose.yml). |
| `INTERNAL_TOKEN` | **Sí** | *(sin default utilizable)* | Token compartido con el API Gateway para las rutas `/internal/**`, enviado en la cabecera `X-Internal-Token`. [`docker-entrypoint.sh`](../docker-entrypoint.sh) aborta con `exit 1` si no está definida; [`application.yml`](../src/main/resources/application.yml) la declara como `${INTERNAL_TOKEN:}` y [`MatchmakingProperties.java`](../src/main/java/com/killerprotocol/matchmaking/config/MatchmakingProperties.java) como `@DefaultValue("")`, es decir, vacío: el contenedor no arranca sin ella. |
| `SPRING_PROFILES_ACTIVE` | No | `compose` | Perfil activo de Spring Boot. [`docker-compose.yml`](../docker-compose.yml) lo declara como `${SPRING_PROFILES_ACTIVE:-compose}`; el servicio `matchmaking-demo` lo fija a `demo`. Valores documentados: `compose` (Redis + RabbitMQ reales), `demo` (`StubServers` en `:9091`/`:9092`, todo en memoria) y vacío (memoria, sin infraestructura externa). |
| `MATCHMAKING_EVENTS_BROKER` | No | `memory` en base; `rabbit` en `compose` | Broker de eventos. `memory` → `InMemoryBrokerClient`; `rabbit` → `RabbitBrokerClient`. [`application.yml`](../src/main/resources/application.yml) usa `${MATCHMAKING_EVENTS_BROKER:memory}` y [`application-compose.yml`](../src/main/resources/application-compose.yml) `${MATCHMAKING_EVENTS_BROKER:rabbit}`. Con `rabbit`, [`RabbitMessagingConfig.java`](../src/main/java/com/killerprotocol/matchmaking/config/RabbitMessagingConfig.java) se activa mediante `@ConditionalOnProperty`. |
| `RABBITMQ_HOST` | No | `localhost` | Host del broker RabbitMQ. [`application-compose.yml`](../src/main/resources/application-compose.yml) usa `${RABBITMQ_HOST:localhost}`; la plantilla lo fija a `rabbitmq` porque dentro de Compose ese es el nombre del servicio. |
| `RABBITMQ_PORT` | No | `5672` | Puerto AMQP de RabbitMQ. Además lo usa [`docker-compose.yml`](../docker-compose.yml) para publicar `5672` en el host. |
| `RABBITMQ_USERNAME` | No | `guest` | Usuario de RabbitMQ. En Compose se propaga como `RABBITMQ_DEFAULT_USER` del contenedor `rabbitmq`. |
| `RABBITMQ_PASSWORD` | No | `guest` | Contraseña de RabbitMQ. En Compose se propaga como `RABBITMQ_DEFAULT_PASS`. **Es un secreto**. |
| `RABBITMQ_MGMT_PORT` | No | `35672` | Puerto publicado en el host para la interfaz web de administración de RabbitMQ (el contenedor escucha en `15672`). Sólo lo consume [`docker-compose.yml`](../docker-compose.yml). |
| `RABBITMQ_VIRTUAL_HOST` | No | `/` | Virtual host de RabbitMQ. |
| `REDIS_HOST` | No | `localhost` | Host del servidor Redis. La plantilla lo fija a `redis`. |
| `REDIS_PORT` | No | `6379` | Puerto del servidor Redis. Además lo usa [`docker-compose.yml`](../docker-compose.yml) para publicar `6379` en el host. |
| `MATCHMAKING_LOCK_NAME` | No | `matchmaking-cycle` | Nombre del lock distribuido del ciclo de emparejamiento (ShedLock sobre Redis). |
| `MATCHMAKING_LOCK_AT_MOST_FOR` | No | `10s` | Ventana máxima de posesión del lock. |
| `MATCHMAKING_LOCK_AT_LEAST_FOR` | No | `0s` | Ventana mínima de posesión del lock. |
| `PROGRESS_BASE_URL` | No | `http://localhost:9091` | URL base del servicio Progreso (ratings). |
| `PROGRESS_CONNECT_TIMEOUT_MS` | No | `500` | Timeout de conexión HTTP a Progreso, en milisegundos. |
| `PROGRESS_READ_TIMEOUT_MS` | No | `1500` | Timeout de lectura HTTP a Progreso, en milisegundos. |
| `ORCHESTRATOR_BASE_URL` | No | `http://localhost:9092` | URL base del servicio Orquestador (asignación de servidores). |
| `ORCHESTRATOR_CONNECT_TIMEOUT_MS` | No | `500` | Timeout de conexión HTTP al Orquestador, en milisegundos. |
| `ORCHESTRATOR_READ_TIMEOUT_MS` | No | `1500` | Timeout de lectura HTTP al Orquestador, en milisegundos. |
| `CORS_ALLOWED_ORIGINS` | No | lista de [`application.yml`](../src/main/resources/application.yml) | Orígenes permitidos para CORS, separados por comas. El default es `http://localhost:8082,http://localhost:3000,http://localhost:5173,http://localhost:5174,http://localhost:5500,https://client.killerprotocol.com`. |
| `GHCR_IMAGE` | No | `ghcr.io/ingesoft-ii/matchmaking-microservice` | Repositorio de la imagen en GitHub Container Registry. Aparece **comentado** en [`env.properties.example`](../env.properties.example); su default efectivo está en [`docker-compose.yml`](../docker-compose.yml) (`${GHCR_IMAGE:-…}`). |
| `GHCR_TAG` | No | `0.9.0` en la plantilla; `0.0.1-SNAPSHOT` en Compose | Etiqueta de la imagen a desplegar. [`env.properties.example`](../env.properties.example) la fija a `0.9.0`; si la variable no llega al proceso, [`docker-compose.yml`](../docker-compose.yml) usa `0.0.1-SNAPSHOT` (la versión del `pom.xml`). |
| `COMPOSE_PULL_POLICY` | No | `missing` | Política de obtención de la imagen (`pull_policy`). Aparece **comentada** en [`env.properties.example`](../env.properties.example); el default efectivo está en [`docker-compose.yml`](../docker-compose.yml) (`${COMPOSE_PULL_POLICY:-missing}`). Con `always` se fuerza la descarga aunque la etiqueta ya exista en el host. |

> **Nota sobre `JAVA_OPTS`.** No forma parte de [`env.properties.example`](../env.properties.example)
> ni de los ficheros YAML, por lo que no se incluye en la tabla: no existe un valor por
> defecto documentado que citar. Sólo aparece como interpolación en
> [`docker-entrypoint.sh`](../docker-entrypoint.sh) (`exec java ${JAVA_OPTS:-} -jar /app/app.jar`),
> es decir, como argumentos opcionales para la JVM del contenedor.

> **Nota sobre `MAVEN_SETTINGS_XML`.** No es una variable de runtime: es un secreto de
> GitHub Actions inyectado como build secret en [`Dockerfile`](../Dockerfile) y en el
> workflow de publicación. Se documenta en [`ci-cd.md`](ci-cd.md).

## 3. Claves `matchmaking.*`

Todas las claves viven bajo el prefijo `matchmaking`, declarado en
[`MatchmakingProperties.java`](../src/main/java/com/killerprotocol/matchmaking/config/MatchmakingProperties.java)
(`@ConfigurationProperties(prefix = "matchmaking")`). La columna *default* es la que
declara el binding (`@DefaultValue`) y la que [`PropertiesConfig.java`](../src/main/java/com/killerprotocol/matchmaking/config/PropertiesConfig.java)
repite como respaldo; la columna *Efecto* indica qué hace la clave en el código.

| Clave | Default | Efecto |
|---|---|---|
| `matchmaking.internal-token` | `""` (vacío) | Token esperado en la cabecera `X-Internal-Token` para las rutas `/internal/**`. Lo compara [`InternalTokenFilter.java`](../src/main/java/com/killerprotocol/matchmaking/adapter/in/web/InternalTokenFilter.java) y lo reenvían los clientes HTTP a Progreso y al Orquestador. Vacío implica que ninguna solicitud interna válida puede autenticarse. |
| `matchmaking.port` | `8082` | Puerto expuesto por el binding. El puerto efectivo del servidor lo fija `server.port` (`${PORT:8082}`) en [`application.yml`](../src/main/resources/application.yml). |
| `matchmaking.cycle-delay-ms` | `2000` | Retardo fijo entre ciclos de emparejamiento (`@Scheduled(fixedDelayString = "${matchmaking.cycle-delay-ms:2000}")` en [`CycleScheduler.java`](../src/main/java/com/killerprotocol/matchmaking/adapter/in/scheduler/CycleScheduler.java)). |
| `matchmaking.cycle.full` | `false` | Activa el ciclo completo (expiración, emparejamiento y cierre). Con `false`, [`MatchmakingConfig.java`](../src/main/java/com/killerprotocol/matchmaking/config/MatchmakingConfig.java) construye `CycleSettings.disabled()`. Los perfiles `compose` y `demo` la fijan a `true`. |
| `matchmaking.cycle.max-wait-sec-ranked` | `300` | Espera máxima del modo `RANKED` dentro de `CycleSettings`. |
| `matchmaking.cycle.max-wait-sec-arcade` | `120` | Espera máxima del modo `ARCADE` dentro de `CycleSettings`. |
| `matchmaking.events.broker` | `memory` | Implementación de publicación de eventos: `memory` o `rabbit`. Condiciona [`RabbitMessagingConfig.java`](../src/main/java/com/killerprotocol/matchmaking/config/RabbitMessagingConfig.java). |
| `matchmaking.events.max-attempts` | `3` | Número máximo de intentos al publicar un evento ([`BrokerPublisher.java`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/broker/BrokerPublisher.java), que aplica `Math.max(1, …)`). |
| `matchmaking.events.initial-backoff-ms` | `200` | Backoff inicial entre reintentos de publicación, en milisegundos; se expone como `Duration` vía `eventsInitialBackoff()`. |
| `matchmaking.events.rabbit.publisher-confirms` | `false` | Activa los *publisher confirms* de Rabbit. [`application-compose.yml`](../src/main/resources/application-compose.yml) lo fija a `true`. |
| `matchmaking.max-wait-sec.ranked` | `300` | Espera máxima del modo `RANKED` usada por el ciclo y por el adaptador de Redis (TTL del ticket). |
| `matchmaking.max-wait-sec.arcade` | `120` | Espera máxima del modo `ARCADE`. |
| `matchmaking.region-default` | `sa-east` | Región por defecto asignada a las partidas. |
| `matchmaking.maps.ranked` | `["Bunker", "Refinery", "Terminal"]` | Mapas candidatos para partidas `RANKED`; se pasan a `RunCycleService` desde [`MatchmakingConfig.java`](../src/main/java/com/killerprotocol/matchmaking/config/MatchmakingConfig.java). |
| `matchmaking.maps.arcade` | `["Arena", "Docks"]` | Mapas candidatos para partidas `ARCADE`. |
| `matchmaking.rating.default` | `1000` | Rating por defecto cuando Progreso no lo proporciona; lo usa [`ProgressClient.java`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/progress/ProgressClient.java) y `CycleSettings`. |
| `matchmaking.rating.cache-ttl-sec` | `60` | TTL de la caché de ratings en [`CachedRatingProvider.java`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/progress/CachedRatingProvider.java) (`Duration.ofSeconds(Math.max(0, …))`). |
| `matchmaking.policy.ranked.base-gap` | `100` | Separación base de rating entre equipos en `RANKED`. |
| `matchmaking.policy.ranked.growth-per-sec` | `2.0` | Crecimiento permitido de la separación por segundo de espera: `|Δrating| <= base-gap + growth-per-sec · espera` (comentario en [`application.yml`](../src/main/resources/application.yml)). |
| `matchmaking.policy.arcade.max-latency-ms` | `120` | Latencia máxima admitida para emparejar en `ARCADE`. |
| `matchmaking.partida-ttl-hours` | `3` | TTL de las partidas en el almacén; [`RedisStore.java`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/redis/RedisStore.java) aplica `Duration.ofHours(Math.max(1, …))`. |
| `matchmaking.clients.max-attempts` | `3` | Reintentos de las llamadas HTTP salientes a Progreso y al Orquestador. |
| `matchmaking.clients.initial-backoff-ms` | `100` | Backoff inicial de esas llamadas; se expone como `clientsInitialBackoff()`. |
| `matchmaking.lock.enabled` | `true` | Existencia del lock distribuido del ciclo. El proveedor ShedLock sólo se registra con el perfil `compose` ([`ShedLockConfig.java`](../src/main/java/com/killerprotocol/matchmaking/config/ShedLockConfig.java)). |
| `matchmaking.lock.name` | `matchmaking-cycle` | Nombre del lock en Redis; lo usa `RedisLockProvider` y la anotación `@SchedulerLock`. |
| `matchmaking.lock.lock-at-most-for` | `10s` | Duración máxima de posesión del lock. |
| `matchmaking.lock.lock-at-least-for` | `0s` | Duración mínima de posesión del lock. |

### Perfiles y sus sobrescrituras

| Clave | `application.yml` | `compose` | `demo` |
|---|---|---|---|
| `matchmaking.events.broker` | `memory` | `rabbit` | `memory` |
| `matchmaking.events.rabbit.publisher-confirms` | `false` | `true` | heredado (`false`) |
| `matchmaking.cycle.full` | `false` (binding) | `true` | `true` |
| `matchmaking.cycle-delay-ms` | `2000` | heredado | `2000` |
| `matchmaking.clients.max-attempts` | `3` | `3` | `3` |
| `matchmaking.clients.initial-backoff-ms` | `100` | `100` | `100` |
| `matchmaking.lock.*` | sólo binding | `enabled: true`, `name`, `lock-at-most-for`, `lock-at-least-for` parametrizados | sin definir |
| `spring.data.redis.host` / `port` | sin definir | `${REDIS_HOST:localhost}` / `${REDIS_PORT:6379}`, `timeout: 2s` | sin definir |
| `spring.rabbitmq.*` | sin definir | `host`, `port`, `username`, `password`, `virtual-host` parametrizados | sin definir |
| `management.endpoint.health.show-details` | sin definir | `when-authorized` | sin definir |

Activación de perfiles, según los propios ficheros:

```bash
# Local con infraestructura real (Redis + RabbitMQ)
./mvnw spring-boot:run -Dspring-boot.run.profiles=compose

# Local sin infraestructura externa (StubServers)
./mvnw spring-boot:run -Dspring-boot.run.profiles=demo

# Integración con Testcontainers (activa el perfil compose en las pruebas)
./mvnw verify -Pintegration
```

## 4. Claves `progress.*`, `orchestrator.*` y `security.cors.*`

| Clave | Default | Efecto |
|---|---|---|
| `progress.base-url` | `http://localhost:9091` | URL base del servicio Progreso (consultas de rating). [`application-compose.yml`](../src/main/resources/application-compose.yml) la parametriza con `${PROGRESS_BASE_URL:http://localhost:9091}`. |
| `progress.connect-timeout-ms` | `500` | Timeout de conexión TCP/HTTP, en milisegundos ([`ProgressClient.java`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/progress/ProgressClient.java)). Parametrizable con `PROGRESS_CONNECT_TIMEOUT_MS`. |
| `progress.read-timeout-ms` | `1500` | Timeout de lectura, en milisegundos. Parametrizable con `PROGRESS_READ_TIMEOUT_MS`. |
| `orchestrator.base-url` | `http://localhost:9092` | URL base del Orquestador (asignación de servidores). Parametrizable con `ORCHESTRATOR_BASE_URL`. |
| `orchestrator.connect-timeout-ms` | `500` | Timeout de conexión al Orquestador. Parametrizable con `ORCHESTRATOR_CONNECT_TIMEOUT_MS`. |
| `orchestrator.read-timeout-ms` | `1500` | Timeout de lectura del Orquestador. Parametrizable con `ORCHESTRATOR_READ_TIMEOUT_MS`. |
| `security.cors.allowed-origins` | `http://localhost:8082`, `http://localhost:3000`, `http://localhost:5173`, `http://localhost:5500`, `https://client.killerprotocol.com` | Orígenes permitidos por [`SecurityProperties.java`](../src/main/java/com/killerprotocol/matchmaking/config/SecurityProperties.java). [`SecurityConfig.java`](../src/main/java/com/killerprotocol/matchmaking/config/SecurityConfig.java) los registra con `GET, POST, DELETE, OPTIONS`, cabeceras `Authorization, Content-Type, Accept, X-Player-Id, X-Request-Id`, credenciales activas y `maxAge = 3600`. |

Dos matices relevantes:

- [`application.yml`](../src/main/resources/application.yml) resuelve CORS con
  `${CORS_ALLOWED_ORIGINS:…}` e incluye además `http://localhost:5174`, un origen que
  **no** está en el default de [`SecurityProperties.java`](../src/main/java/com/killerprotocol/matchmaking/config/SecurityProperties.java).
  En la práctica gana el YAML, porque el binding manual de
  [`PropertiesConfig.java`](../src/main/java/com/killerprotocol/matchmaking/config/PropertiesConfig.java)
  sólo usa su `orElseGet` cuando el binding falla por completo.
- Los timeouts de Progreso y Orquestador se aplican sobre el `SimpleClientHttpRequestFactory`
  del `RestClient` de cada adaptador; si la URL base se define por variable de entorno,
  debe incluir esquema y puerto (`http://host:puerto`).

## 5. Endpoints de gestión

Bloque `management` de [`application.yml`](../src/main/resources/application.yml):

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info,prometheus
  endpoint:
    health:
      probes:
        enabled: true
      group:
        readiness:
          include: ping,matchmakingStore
  health:
    ping:
      enabled: true
```

| Configuración | Valor | Significado |
|---|---|---|
| `management.endpoints.web.exposure.include` | `health,info,prometheus` | Sólo se exponen por web el health, la información de la aplicación y las métricas Prometheus. |
| `management.endpoint.health.probes.enabled` | `true` | Habilita los probes de liveness y readiness. |
| `management.endpoint.health.group.readiness.include` | `ping,matchmakingStore` | La comprobación de readiness agrega el ping estándar y el indicador del almacén, registrado como `@Component("matchmakingStore")` en [`StoreHealthIndicator.java`](../src/main/java/com/killerprotocol/matchmaking/adapter/out/health/StoreHealthIndicator.java). |
| `management.health.ping.enabled` | `true` | Activa el componente `ping` usado por el grupo anterior. |
| `management.endpoint.health.show-details` | `when-authorized` en el perfil `compose` | Sólo en [`application-compose.yml`](../src/main/resources/application-compose.yml): los detalles del health no se publican sin autorización. |

Consecuencias operativas:

- El `HEALTHCHECK` de la imagen y de Compose apunta a `http://localhost:${PORT}/actuator/health/readiness`
  ([`Dockerfile`](../Dockerfile), [`docker-compose.yml`](../docker-compose.yml)); al depender
  del almacén, un Redis caído marca el contenedor no listo.
- [`SecurityConfig.java`](../src/main/java/com/killerprotocol/matchmaking/config/SecurityConfig.java)
  deja `/actuator/**` en `permitAll()`, así que estos endpoints no exigen la cabecera
  `X-Player-Id`.
- El detalle de métricas, trazabilidad de peticiones y scrapeo de Prometheus se cubre en
  el documento de observabilidad de esta misma carpeta.

## 6. `env.properties`

`env.properties` es el fichero que aporta las variables de entorno del stack. **No se
versiona**: [`../.gitignore`](../.gitignore) incluye `env.properties` (y también `.env/`).
La plantilla [`env.properties.example`](../env.properties.example) sí se versiona y
contiene todas las variables de la con comentarios explicativos.

Creación y uso:

```bash
# 1. Crear el fichero local a partir de la plantilla
cp env.properties.example env.properties

# 2. Editar los valores: INTERNAL_TOKEN es obligatorio; ajusta credenciales de
#    RabbitMQ/Redis y las URLs de Progreso y Orquestador si no están en localhost.

# 3. Levantar el stack (Compose exige el fichero)
docker compose pull && docker compose up -d
```

Docker Compose lo consume mediante `env_file`, declarado en el ancla `x-service` de
[`docker-compose.yml`](../docker-compose.yml):

```yaml
x-service: &service
  env_file:
    - path: env.properties
      required: true
```

`required: true` implica que **el stack no arranca** si falta `env.properties`; y aunque
estuviera presente, [`docker-entrypoint.sh`](../docker-entrypoint.sh) aborta si
`INTERNAL_TOKEN` está vacío:

```
[matchmaking] ERROR: la variable INTERNAL_TOKEN no está definida.
```

Comportamiento por perfil respecto a `env.properties`:

| Perfil | Cómo se activa | Efecto sobre las variables |
|---|---|---|
| `compose` | `SPRING_PROFILES_ACTIVE=compose` (default en [`docker-compose.yml`](../docker-compose.yml)) | Redis y RabbitMQ reales; broker `rabbit` por defecto. |
| `demo` | `docker compose --profile demo up -d` | El servicio `matchmaking-demo` fija `SPRING_PROFILES_ACTIVE: demo`; `StubServers` en `:9091`/`:9092`, todo en memoria. |
| vacío | sin `SPRING_PROFILES_ACTIVE` | Memoria, sin infraestructura externa. |

## 7. Secretos

Reglas que se desprenden del estado actual del repositorio:

| Secreto | Dónde vive | Por qué |
|---|---|---|
| `INTERNAL_TOKEN` | `env.properties` local o variables del orquestador de despliegue. **Nunca** en la imagen ni en git. | [`docker-entrypoint.sh`](../docker-entrypoint.sh) lo exige en runtime; [`Dockerfile`](../Dockerfile) no lo declara como `ARG`/`ENV`, así que no puede quedar horneado en la imagen. |
| `RABBITMQ_USERNAME` / `RABBITMQ_PASSWORD` | `env.properties`. | [`docker-compose.yml`](../docker-compose.yml) los pasa al contenedor como `RABBITMQ_DEFAULT_USER`/`RABBITMQ_DEFAULT_PASS`. Los defaults de la plantilla son `guest`/`guest` y sólo son válidos en local. |
| `MAVEN_SETTINGS_XML` | GitHub Actions (secret del repositorio). | Se inyecta como build secret en [`Dockerfile`](../Dockerfile) (`--mount=type=secret,id=maven_settings,required=false`, copiado a `/root/.m2/settings.xml` si existe) y en el workflow de publicación (`.github/workflows/docker.yml`). Es opcional: sólo hace falta para repositorios Maven privados. |

Prácticas asociadas:

- `env.properties` está ignorado por git; no lo fuerces con `git add -f`.
- La imagen de runtime se ejecuta como usuario sin privilegios (`useradd --system --uid
  1001 app` y `USER app` en [`Dockerfile`](../Dockerfile)), por lo que tampoco puede
  esperar escribir configuración en disco.
- No registres el contenido de `INTERNAL_TOKEN` ni de las credenciales de Rabbit en logs;
  [`InternalTokenFilter.java`](../src/main/java/com/killerprotocol/matchmaking/adapter/in/web/InternalTokenFilter.java)
  sólo registra el método y el URI cuando falta el token.
- Rota el token y las credenciales si alguna vez se compartieron fuera del entorno
  previsto: al no estar en git, no hay historial que limpiar, pero sí pueden existir
  copias sueltas de `env.properties` en otros hosts.

---

Documentos relacionados de esta carpeta: [`despliegue.md`](despliegue.md) (Compose,
perfiles e imagen), [`api.md`](api.md) (endpoints HTTP), [`flujos.md`](flujos.md)
(ciclo de emparejamiento) y [`ci-cd.md`](ci-cd.md) (build y publicación de la imagen).
