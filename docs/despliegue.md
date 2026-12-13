| Fuente | Qué aporta |
|---|---|
| [`docker-compose.yml`](../docker-compose.yml) | Servicios, ancla `x-service`, cadena de imagen, `pull_policy`, perfiles, volúmenes y red |
| [`Dockerfile`](../Dockerfile) | Build multistage, usuario `app` (uid 1001), `HEALTHCHECK`, build secret de Maven |
| [`docker-entrypoint.sh`](../docker-entrypoint.sh) | Validación de `INTERNAL_TOKEN` y arranque de la JVM |
| [`.github/workflows/docker.yml`](../.github/workflows/docker.yml) | Etiquetas publicadas en GHCR (jobs `version` e `imagen`) |
| [`env.properties.example`](../env.properties.example) | Plantilla de variables, entre ellas `GHCR_*` y `COMPOSE_PULL_POLICY` |

## Stack de Docker Compose

[`docker-compose.yml`](../docker-compose.yml) declara el proyecto con `name: matchmaking`
y un ancla reutilizable que concentra lo común a los dos servicios de aplicación:

```yaml
x-service: &service
  env_file:
    - path: env.properties
      required: true
  image: ${GHCR_IMAGE:-ghcr.io/ingesoft-ii/matchmaking-microservice}:${GHCR_TAG:-0.0.1-SNAPSHOT}
  build:
    context: .
    dockerfile: Dockerfile
  pull_policy: ${COMPOSE_PULL_POLICY:-missing}
```

Cuatro servicios, repartidos en dos perfiles de Compose (ver
[Perfiles de compose](#perfiles-de-compose-compose-y-demo)):

| Servicio | Contenedor | Imagen | Puertos (host → contenedor) | Volúmenes | Healthcheck |
|---|---|---|---|---|---|
| `matchmaking` | `matchmaking-service` | `${GHCR_IMAGE:-ghcr.io/ingesoft-ii/matchmaking-microservice}:${GHCR_TAG:-0.0.1-SNAPSHOT}` | `${PORT:-8082}` → `8082` | ninguno | `wget -qO- http://localhost:${PORT:-8082}/actuator/health/readiness` — 15 s, 5 s de timeout, 5 reintentos, arranque 40 s |
| `redis` | `matchmaking-redis` | `redis:7-alpine` | `${REDIS_PORT:-6379}` → `6379` | `redis-data:/data` | `redis-cli ping` — 10 s, 3 s, 5 reintentos, arranque 10 s |
| `rabbitmq` | `matchmaking-rabbitmq` | `rabbitmq:3.13-management-alpine` | `${RABBITMQ_PORT:-5672}` → `5672` y `${RABBITMQ_MGMT_PORT:-35672}` → `15672` | `rabbitmq-data:/var/lib/rabbitmq` | `rabbitmq-diagnostics -q ping` — 15 s, 10 s, 5 reintentos, arranque 30 s |
| `matchmaking-demo` | `matchmaking-demo` | la misma cadena que `matchmaking` | `${PORT:-8082}` → `8082` | ninguno | idéntico al de `matchmaking` |

Detalles operativos que conviene fijar:

- **Persistencia.** `redis` arranca con `command: redis-server --appendonly yes`, de modo
  que el conjunto de datos se conserve en el volumen `redis-data` entre reinicios del
  contenedor. RabbitMQ persiste su estado en `rabbitmq-data`.
- **Credenciales del broker.** [`docker-compose.yml`](../docker-compose.yml) pasa
  `${RABBITMQ_USERNAME:-guest}` y `${RABBITMQ_PASSWORD:-guest}` como
  `RABBITMQ_DEFAULT_USER`/`RABBITMQ_DEFAULT_PASS`. Los defaults `guest`/`guest` solo son
  aceptables en local; en cualquier otro entorno defínelos en `env.properties` (ver
  [`configuracion.md`](configuracion.md)).
- **Gestión de RabbitMQ.** El contenedor escucha en `15672`, pero Compose publica ese
  puerto en el host como `35672` (`${RABBITMQ_MGMT_PORT:-35672}`); la interfaz web se abre
  en `http://localhost:35672`.
- **Reinicio.** Los cuatro servicios usan `restart: unless-stopped`.
- **`PORT` es una sola variable.** La usan a la vez el mapeo de puertos, la variable de
  entorno del contenedor, la comprobación de salud de Compose y el `HEALTHCHECK` de la
  imagen. Cambiarla en `env.properties` cambia las cuatro cosas a la vez.

## Servicios y topología de red

Los tres servicios del perfil `compose` comparten la red bridge `matchmaking-network`, y
el arranque está ordenado por salud, no por simple presencia:

```yaml
depends_on:
  redis:
    condition: service_healthy
  rabbitmq:
    condition: service_healthy
```

```mermaid
flowchart LR
    GW["API Gateway<br/>(fuera de este compose)"] -->|":8082 /api/v1/**"| MM["matchmaking-service"]
    MM -->|"matchmaking-network"| R["matchmaking-redis<br/>redis:7-alpine"]
    MM -->|"matchmaking-network"| Q["matchmaking-rabbitmq<br/>rabbitmq:3.13-management-alpine"]
    PR["Progreso<br/>(fuera de este compose)"]
    OR["Orquestador<br/>(fuera de este compose)"]
    MM -->|"HTTP /internal/**"| PR
    MM -->|"HTTP /internal/**"| OR
    Q -.->|"partida.creada / partida.finalizada"| GW
```

Consecuencias para el operador:

- **Nombres de servicio como hosts.** Dentro de la red, `redis` y `rabbitmq` se resuelven
  por su nombre de Compose. [`env.properties.example`](../env.properties.example) los fija
  a esos valores (`REDIS_HOST=redis`, `RABBITMQ_HOST=rabbitmq`);
  [`application-compose.yml`](../src/main/resources/application-compose.yml) los declara
  como `${REDIS_HOST:localhost}` y `${RABBITMQ_HOST:localhost}`, de modo que el mismo
  perfil funciona en local (donde la infraestructura está en `localhost`) y en el stack.
- **Puertos publicados vs. red interna.** `6379` y `5672`/`15672` se publican en el host
  para depuración. El tráfico entre servicios nunca sale de `matchmaking-network`.
- **Progreso y el Orquestador no forman parte de este compose.** Deben apuntar fuera del
  stack; ver [Requisitos de infraestructura externa](#requisitos-de-infraestructura-externa).

## Perfiles de compose (`compose` y `demo`)

Dos palabras distintas que a menudo se confunden:

| Concepto | Quién lo resuelve | Valores | Efecto |
|---|---|---|---|
| **Perfil de Compose** | Docker Compose (`profiles:` en el YAML, o `--profile`) | `compose`, `demo` | Decide **qué contenedores** se crean |
| **Perfil de Spring** | La aplicación (`SPRING_PROFILES_ACTIVE`) | `compose`, `demo`, o vacío | Decide **cómo se cablea** la aplicación (broker, almacén, ciclo) |

Se llaman igual por convención, pero no son lo mismo: un perfil de Compose puede arrancar
un contenedor con cualquier perfil de Spring, y a la inversa. La selección de perfil de
Spring y sus claves se documenta en [`configuracion.md`](configuracion.md); aquí sólo
importa el efecto sobre el stack.

**Perfil `compose`** — infraestructura real. Lo activan los tres servicios de
[`docker-compose.yml`](../docker-compose.yml) (`profiles: - compose`):

```bash
docker compose --profile compose up -d
```

`matchmaking` arranca con `SPRING_PROFILES_ACTIVE: ${SPRING_PROFILES_ACTIVE:-compose}`,
Redis y RabbitMQ reales y ShedLock activo sobre Redis
([`application-compose.yml`](../src/main/resources/application-compose.yml) fija
`matchmaking.lock.enabled: true` y `cycle.full: true`).

> **Importante.** Ningún servicio del fichero queda activo por defecto: `docker compose up -d`
> sin perfil **no levanta nada** (`docker compose config --services` no lista ninguno).
> Los perfiles de Compose se activan con `--profile` o con la variable `COMPOSE_PROFILES`:
>
> ```bash
> COMPOSE_PROFILES=compose docker compose up -d
> ```
>
> No confundir con `SPRING_PROFILES_ACTIVE`, que es la variable de la aplicación y **no**
> activa perfiles de Compose.

**Perfil `demo`** — un único contenedor, sin infraestructura externa. Lo activa el
servicio `matchmaking-demo`, que fija `SPRING_PROFILES_ACTIVE: demo`:

```bash
docker compose --profile demo up -d
```

En ese perfil la aplicación arranca sus `StubServers` en `:9091` (Progreso) y `:9092`
(Orquestador) y usa un broker en memoria (`matchmaking.events.broker: memory` en
[`application-demo.yml`](../src/main/resources/application-demo.yml)). No se crean ni
`redis` ni `rabbitmq`, por lo que no hay volúmenes de datos ni dependencias externas.

> **Conflicto de puerto.** `matchmaking` y `matchmaking-demo` publican ambos
> `${PORT:-8082}`. Levantar los dos perfiles a la vez hace que el segundo falle al
> publicar el puerto. Usa uno u otro, o cambia `PORT` en `env.properties` para el segundo.

## Configuración de secretos y `env.properties`

Compose exige el fichero: el ancla `x-service` lo declara con
`env_file: - path: env.properties, required: true`. Si falta, `docker compose up` aborta
antes de crear nada. El fichero `env.properties` **no se versiona**
([`.gitignore`](../.gitignore) lo incluye); la plantilla
[`env.properties.example`](../env.properties.example) sí.

```bash
cp env.properties.example env.properties
# Edita INTERNAL_TOKEN (obligatorio) y, si no es local, las credenciales de RabbitMQ.
```

El segundo filtro es el contenedor: [`docker-entrypoint.sh`](../docker-entrypoint.sh)
valida la variable antes de lanzar la JVM y sale con código 1 si está vacía:

```
[matchmaking] ERROR: la variable INTERNAL_TOKEN no está definida.
[matchmaking]        Crea env.properties a partir de env.properties.example
[matchmaking]        y define INTERNAL_TOKEN antes de levantar el stack.
```

`INTERNAL_TOKEN` es el token compartido con el API Gateway para las rutas `/internal/**`
(cabecera `X-Internal-Token`). No hay default utilizable: el binding lo declara vacío
(`@DefaultValue("")` en [`MatchmakingProperties.java`](../src/main/java/com/killerprotocol/matchmaking/config/MatchmakingProperties.java)),
así que un token vacío deja el servicio sin autenticación interna válida.

Reglas de higiene, derivadas del estado del repositorio:

- No escribas secretos en [`docker-compose.yml`](../docker-compose.yml), en el
  [`Dockerfile`](../Dockerfile) ni en la documentación: van en `env.properties` (runtime)
  o en el gestor de secretos del orquestador de despliegue.
- La imagen no puede llevar el token horneado: [`Dockerfile`](../Dockerfile) no lo declara
  como `ARG`/`ENV`, y el proceso corre como usuario sin privilegios (`USER app`).
- Rota el token si alguna vez se compartió fuera del entorno previsto. Al no estar en git
  no hay historial que limpiar, pero sí pueden existir copias sueltas del fichero.

El detalle completo de variables y secretos está en [`configuracion.md`](configuracion.md).

## Imagen del contenedor

[`Dockerfile`](../Dockerfile) es un build de dos etapas con BuildKit
(`# syntax=docker/dockerfile:1`):

| Etapa | Base | Qué hace |
|---|---|---|
| `build` | `eclipse-temurin:21-jdk` | Instala Maven `3.9.16`, copia `pom.xml` y ejecuta `dependency:go-offline`; después copia `src` y empaqueta con `mvn -B -ntp package -DskipTests` |
| `runtime` | `eclipse-temurin:21-jre` | Crea el usuario del sistema `app` (uid `1001`), copia el JAR y el entrypoint con `--chown=app:app`, aplica `USER app`, `EXPOSE ${PORT}` y el `HEALTHCHECK` |

Puntos relevantes para Ops:

- **Secretos de build con BuildKit.** Las dos fases de Maven montan
  `--mount=type=secret,id=maven_settings,required=false` y sólo copian el fichero a
  `/root/.m2/settings.xml` si existe. Por eso el build funciona sin configurar nada, y un
  repositorio Maven privado se resuelve inyectando el secreto (`MAVEN_SETTINGS_XML` en el
  workflow, ver [`ci-cd.md`](ci-cd.md)) sin que quede capturado en ninguna capa.
- **Caché de dependencias.** `--mount=type=cache,target=/root/.m2` separa la descarga de
  dependencias de la compilación: tocar `src` no vuelve a bajar el árbol de Maven.
- **Usuario sin privilegios.** `useradd --system --uid 1001 app` + `USER app`. El proceso
  no escribe configuración en disco; toda la configuración entra por variables de entorno.
- **Puerto parametrizable.** `ARG PORT=8082` / `ENV PORT=${PORT}` alimentan `EXPOSE` y el
  `HEALTHCHECK`; coincide con el `${PORT:-8082}` de Compose.
- **Comprobación de salud en la propia imagen:**

  ```dockerfile
  HEALTHCHECK --interval=15s --timeout=5s --start-period=40s --retries=5 \
    CMD wget -qO- http://localhost:${PORT}/actuator/health/readiness || exit 1
  ```

  Los mismos parámetros se repiten en el `healthcheck` de Compose, así que el criterio de
  "sano" es idéntico venga del origen que venga. Al depender del grupo `readiness`
  (`ping` + `matchmakingStore`), un Redis caído marca el contenedor como no listo.
- **Entrypoint.** `ENTRYPOINT ["./docker-entrypoint.sh"]` (forma *exec*, sin shell
  intermedio), con `chmod 555` sobre el script.

Construcción manual de la imagen, sin pasar por Compose:

```bash
docker build -t matchmaking-microservice:local .
```

## Etiquetas de imagen en GHCR

### Cadena de resolución

La imagen que despliega el stack se resuelve en
[`docker-compose.yml`](../docker-compose.yml) así:

```
${GHCR_IMAGE:-ghcr.io/ingesoft-ii/matchmaking-microservice}:${GHCR_TAG:-0.0.1-SNAPSHOT}
```

Es decir: repositorio `ghcr.io/ingesoft-ii/matchmaking-microservice` salvo que se fije
`GHCR_IMAGE`, y etiqueta `0.0.1-SNAPSHOT` salvo que se fije `GHCR_TAG`. Esa `0.0.1-SNAPSHOT`
es la versión declarada en [`pom.xml`](../pom.xml). Ojo con la diferencia entre la
plantilla y el compose: [`env.properties.example`](../env.properties.example) fija
`GHCR_TAG=0.9.0`, mientras que el default de Compose es `0.0.1-SNAPSHOT`. **Qué etiqueta
se usa siempre es lo que pone `GHCR_TAG` en `env.properties`** (o en el entorno de
despliegue); el default de Compose sólo actúa si la variable no llega.

### Etiquetas publicadas

Las genera [`docker.yml`](../.github/workflows/docker.yml) con `docker/metadata-action`
sobre `env.IMAGEN`, y las publica el job `imagen` (que depende del job `version`, extrae
la versión del POM con `help:evaluate`):

| Etiqueta | Cuándo se publica | Uso |
|---|---|---|
| `<versión-del-POM>` (`type=raw,value=${{ needs.version.outputs.version }}`) | En cada push a `main` y en cada tag `v*` | Etiqueta por defecto de Compose. Hoy resuelve a `0.0.1-SNAPSHOT` |
| `latest` (`type=raw,value=latest,enable={{is_default_branch}}`) | Sólo en la rama por defecto | Seguimiento de la última compilación de `main` |
| `sha-<corto>` (`type=sha,prefix=sha-,format=short`) | En cada build del workflow | **Inmutable**: identifica un commit concreto |
| `<etiqueta-git>` (`type=ref,event=tag`) | Sólo en eventos de tag `v*` | Versiones liberadas |

Disparo del workflow: `push` a `main`, `push` de tags `v*`, y `workflow_run` del workflow
`CI` en `main` cuando su conclusión es `success`. Autenticación con `secrets.GITHUB_TOKEN`
y permisos `packages: write`; el build usa caché de GitHub Actions (`cache-from/to:
type=gha,mode=max`) y pasa el secreto `maven_settings`.

> **Estado real del registro.** Consultando la API de GHCR, `ingesoft-ii/matchmaking-microservice`
> publica **hoy únicamente `latest` y `v0.8.0`**. La etiqueta `0.0.1-SNAPSHOT` (la versión
> del POM, y por tanto el default de Compose) **todavía no está publicada**: se publicará
> en el próximo push a `main` que ejecute este workflow. No desplegues con el default
> esperando encontrar esa etiqueta en el registro.

### Versionar el despliegue sin editar ficheros

El flujo previsto es fijar la etiqueta por entorno y volver a tirar del stack:

```bash
GHCR_TAG=v0.8.0 docker compose pull && docker compose up -d
```

Para producción, la opción reproducible es la etiqueta inmutable por commit
(`sha-<corto>`), porque no se sobrescribe nunca:

```bash
GHCR_TAG=sha-abcdef1 docker compose pull && docker compose up -d
```

El detalle de los jobs y los secretos del pipeline está en [`ci-cd.md`](ci-cd.md).

## Política de descarga

El ancla `x-service` fija `pull_policy: ${COMPOSE_PULL_POLICY:-missing}`. Valores válidos
y cuándo usar cada uno:

| `COMPOSE_PULL_POLICY` | Comportamiento de `docker compose up` | Cuándo usarlo |
|---|---|---|
| `missing` (**default**) | Descarga la imagen sólo si no existe ya en el host con esa etiqueta | Operación normal: evita descargas repetidas y permite arrancar sin red |
| `always` | Descarga siempre, aunque la etiqueta ya exista localmente | Cuando la etiqueta puede haberse sobrescrito (por ejemplo, volver a `latest` tras un push a `main`) |
| `never` | Usa la imagen local y **falla** si no está | Hosts aislados o imágenes construidas localmente con `--build` |

```bash
COMPOSE_PULL_POLICY=always docker compose up -d
```

Riesgo de las etiquetas móviles: con `latest`, un host que ya tiene la imagen nunca la
refresca si la política es `missing`. O bien usa `always`, o bien —recomendado— fija una
etiqueta inmutable (`sha-*` o `v*`) y olvídate de la ambigüedad.

## Construcción local frente a descarga de imagen

El ancla declara **las dos cosas**: `image:` (para descargar) y `build:` (contexto `.` y
`Dockerfile`). Por eso:

```bash
docker compose up -d --build
```

`--build` fuerza la reconstrucción desde el código local aunque el flujo por defecto
descargue la imagen publicada. La imagen resultante se etiqueta con la cadena `image:`
(`ghcr.io/ingesoft-ii/matchmaking-microservice:<GHCR_TAG>`), así que puede tapar la
descarga posterior si no se cambia la política a `never` o la etiqueta.

Cuándo usar cada ruta:

| Situación | Comando |
|---|---|
| Desplegar lo publicado | `docker compose pull && docker compose up -d` |
| Probar cambios locales del código | `docker compose up -d --build` |
| Host sin acceso al registro | `docker compose up -d --build` y `COMPOSE_PULL_POLICY=never` |

## Arranque, validación en runtime y healthcheck

Secuencia completa, válida en bash y en `cmd`:

```bash
# 1. Crear la configuración local (obligatorio: env_file required: true)
cp env.properties.example env.properties
#    → edita INTERNAL_TOKEN; ajusta credenciales y URLs si no es local

# 2. Descargar las imágenes del stack
docker compose pull

# 3. Levantar en segundo plano
docker compose up -d
```

Salida esperada del paso 3:

```
[+] Running 4/4
 ✔ Container matchmaking-redis     Started
 ✔ Container matchmaking-rabbitmq  Started
 ✔ Container matchmaking-service    Started
```

Verificación de que el servicio responde:

```bash
curl http://localhost:8082/actuator/health/readiness
```

```json
{"status":"UP"}
```

Comprobaciones de estado, en este orden:

```bash
docker compose ps                       # estado y health de cada contenedor
docker compose logs -f matchmaking      # logs del servicio
docker inspect --format '{{json .State.Health}}' matchmaking-service
```

Si algo falla, las causas más frecuentes y su lectura:

| Síntoma | Causa | Acción |
|---|---|---|
| `docker compose up` pide `env.properties` | Falta el fichero (`required: true`) | Ejecuta el paso 1 |
| El contenedor sale con `INTERNAL_TOKEN no está definida` | Variable ausente o vacía | Defínela en `env.properties` |
| `matchmaking` en `health: starting` más de 40 s | Arranque lento o Redis/RabbitMQ no listos | `docker compose logs matchmaking` y `docker compose ps` |
| `readiness` devuelve `DOWN` | El indicador `matchmakingStore` falla | Revisa Redis (`docker compose logs redis`) |
| `pull access denied` | La etiqueta no existe en GHCR | Consulta las etiquetas publicadas; usa `v0.8.0` o `latest` |

Parada y limpieza:

```bash
docker compose down     # detiene y elimina contenedores y red
```

> **Nota.** `docker compose down` **conserva los volúmenes** `redis-data` y
> `rabbitmq-data`. Borrarlos (`docker compose down -v`) es una operación **destructiva e
> irreversible**: elimina los tickets, las partidas y la durable queue del broker. No la
> ejecutes sin confirmación explícita del responsable del entorno.

## Operación: logs, verificación y apagado

Operación diaria del stack:

| Tarea | Comando |
|---|---|
| Logs en vivo del servicio | `docker compose logs -f matchmaking` |
| Logs de la infraestructura | `docker compose logs -f redis rabbitmq` |
| Estado y salud | `docker compose ps` |
| Comprobación manual | `curl http://localhost:8082/actuator/health/readiness` |
| Parar el stack | `docker compose down` |
| Actualizar a otra versión | Fijar `GHCR_TAG` y volver a tirar (abajo) |

**Actualización.** El procedimiento es cambiar la etiqueta y volver a descargar; no hace
falta reconstruir nada:

```bash
GHCR_TAG=v0.8.0 docker compose pull && docker compose up -d
```

Compose recrea sólo los contenedores cuya configuración ha cambiado, así que si la nueva
etiqueta resuelve a la misma imagen, no hay recreación.

**Restricción de concurrencia.** El ciclo de emparejamiento usa un lock distribuido sobre
Redis (`matchmaking.lock.name`, con ShedLock registrado sólo en el perfil `compose`).
Eso permite escalar réplicas del servicio sin que el ciclo se ejecute en paralelo, pero
implica que **Redis es un componente crítico**: si no está disponible, el ciclo no puede
tomar el lock.

**Métricas.** El scrapeo de Prometheus y el detalle del actuator se documentan en el
documento de observabilidad de esta misma carpeta; los endpoints expuestos y sus claves
de `management` se describen en [`configuracion.md`](configuracion.md).

## Requisitos de infraestructura externa

El stack **no** despliega Progreso ni el Orquestador. Sus URLs se configuran con
`PROGRESS_BASE_URL` y `ORCHESTRATOR_BASE_URL`, y deben apuntar al **API Gateway** de la
plataforma (o, en desarrollo, a los servicios levantados aparte), nunca a contenedores de
este compose: aquí no existe ningún servicio que las albergue.

| Variable | Default en la plantilla | Apuntar a |
|---|---|---|
| `PROGRESS_BASE_URL` | `http://localhost:9091` | API Gateway / servicio Progreso |
| `ORCHESTRATOR_BASE_URL` | `http://localhost:9092` | API Gateway / servicio Orquestador |

Los timeouts de esas llamadas (`*_CONNECT_TIMEOUT_MS`, `*_READ_TIMEOUT_MS`) y su
reintentos (`matchmaking.clients.*`) se documentan en [`configuracion.md`](configuracion.md).
Si la URL base se define por variable de entorno, debe incluir esquema y puerto
(`http://host:puerto`).

Excepción: en el perfil `demo` los `StubServers` ocupan esos dos puertos dentro del propio
contenedor, por lo que en ese perfil los defaults sí son válidos y no hay dependencias
externas.

---

Documentos relacionados de esta carpeta: [`configuracion.md`](configuracion.md)
(variables, claves y secretos), [`ci-cd.md`](ci-cd.md) (workflows y publicación de la
imagen), [`arquitectura.md`](arquitectura.md) (vista de contenedores) y
[`api.md`](api.md) (endpoints HTTP). El detalle de actuator y métricas se documenta en el
documento de observabilidad de esta carpeta.
