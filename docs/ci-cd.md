| Fuente | Qué aporta |
|---|---|
| [`.github/workflows/ci.yml`](../.github/workflows/ci.yml) | Disparadores, permisos y pasos del job `ci` (checkout, Java 21, `verify`) |
| [`.github/workflows/docker.yml`](../.github/workflows/docker.yml) | Disparadores, permisos, jobs `version` e `imagen`, matriz de etiquetas y secretos |
| [`pom.xml`](../pom.xml) | Versión del proyecto (`<version>`) y plugins que condiciona `verify` |
| [`Dockerfile`](../Dockerfile) | Build multistage que consume el build secret `maven_settings` |

## Índice de secciones

1. [Visión general](#1-visión-general)
2. [Workflow `CI`](#2-workflow-ci)
3. [Workflow `docker.yml`](#3-workflow-dockeryml)
4. [Estrategia de versionado de la imagen](#4-estrategia-de-versionado-de-la-imagen)
5. [Cortar una release](#5-cortar-una-release)
6. [Secretos requeridos](#6-secretos-requeridos)
7. [Diagnóstico de fallos comunes](#7-diagnóstico-de-fallos-comunes)

## 1. Visión general

El pipeline tiene dos etapas encadenadas: un workflow de **verificación** (`CI`) que se
ejecuta en cada pull request y en cada push a `main`, y un workflow de **publicación**
(`docker.yml`) que reutiliza la verificación vía `workflow_run` y construye la imagen
multistage del [`Dockerfile`](../Dockerfile) contra el registro GHCR.

```mermaid
flowchart TD
    A["pull_request / push a main"] --> B["CI<br/>job ci<br/>mvnw -B -ntp verify"]
    B -->|"conclusion: success"| C["docker.yml<br/>workflow_run de CI en main"]
    D["push a main"] --> E["docker.yml"]
    F["push de tag v*"] --> E
    E --> G["job: version<br/>mvn help:evaluate<br/>project.version"]
    G -->|"needs: version"| H["job imagen<br/>metadata-action + build-push-action"]
    H --> I["GHCR<br/>ghcr.io/ingesoft-ii/matchmaking-microservice"]
```

Dos detalles de la cadena importan a la hora de diagnosticar:

- `docker.yml` **no confía en el push a `main` como prueba de calidad**: cuando se dispara
  por `workflow_run`, el job `imagen` solo se ejecuta si la conclusión del `CI` previo fue
  `success` (ver §3.2).
- El job `imagen` depende de `version` (`needs: version`) porque una de las etiquetas que
  publica es la versión declarada en el POM.

## 2. Workflow `CI`

[`ci.yml`](../.github/workflows/ci.yml) define un único job (`ci`, "Compilación y
pruebas") sobre `ubuntu-latest`.

### 2.1 Disparadores

| Evento | Ámbito | Efecto |
|---|---|---|
| `pull_request` | Cualquier rama, sin filtro | Verifica la propuesta antes de fusionarla |
| `push` | Solo `branches: [main]` | Verifica `main` tras cada integración |

No hay `workflow_dispatch` ni programado: el CI solo corre por actividad en ramas o PR.

### 2.2 Permisos

```yaml
permissions:
  contents: read
```

Solo lectura sobre el contenido del repositorio, suficiente para `actions/checkout`. El
workflow no publica paquetes ni escribe nada en GitHub.

### 2.3 Pasos

| Paso | Acción / comando | Detalle |
|---|---|---|
| Checkout | `actions/checkout@v4` | Descarga el commit del evento |
| `Configurar Java 21` | `actions/setup-java@v4` | `distribution: temurin`, `java-version: '21'`, `cache: maven` |
| `Verificación Maven (verify)` | `./mvnw -B -ntp verify` | Compila y ejecuta la verificación con el wrapper del proyecto |

Los flags de Maven son los habituales de CI: `-B` (modo no interactivo, sin colores ni
prompts) y `-ntp` (`--no-transfer-progress`, sin el progreso de descarga por artifact, que
ensucia el log). El wrapper [`mvnw`](../mvnw) garantiza la misma versión de Maven en local
y en el runner.

### 2.4 Qué ejecuta realmente `verify`

La fase `verify` de Maven agrupa `test` y las comprobaciones posteriores. En este proyecto,
tal como está configurado [`pom.xml`](../pom.xml):

| Plugin | Fase | Comportamiento en el CI |
|---|---|---|
| `maven-surefire-plugin` | `test` | Ejecuta las pruebas unitarias. **Excluye `**/*IT.java`**, de modo que las pruebas de integración con Testcontainers no se ejecutan en el pipeline |
| `maven-failsafe-plugin` | `integration-test` / `verify` | Existe, pero queda desactivado: `<skipITs>${skipITs}</skipITs>` y la propiedad `skipITs` vale `true` por defecto. Solo se activaría con el perfil `integration` (`-P integration`) |
| `jacoco-maven-plugin` | `prepare-agent` + `report` | Genera el agente y el reporte de cobertura en la fase `test`. El workflow **no publica ni sube** el reporte a ningún sitio |
| ArchUnit (`archunit-junit5`) | vía surefire | [`HexagonalArchitectureTest`](../src/test/java/com/killerprotocol/matchmaking/architecture/HexagonalArchitectureTest.java) es una clase de test normal: si una regla arquitectural se viola, **el test falla y por tanto falla `verify`**, bloqueando el PR y el push a `main` |

En resumen: un push a `main` queda validado por las pruebas unitarias y por las reglas de
arquitectura hexagonal; las pruebas de integración no forman parte de esta verificación
automática.

## 3. Workflow `docker.yml`

[`docker.yml`](../.github/workflows/docker.yml) publica la imagen del servicio en GHCR y
declara el registro en la variable de nivel de workflow:

```yaml
env:
  IMAGEN: ghcr.io/ingesoft-ii/matchmaking-microservice
```

### 3.1 Disparadores

| Evento | Filtro | Resultado |
|---|---|---|
| `push` | `branches: [main]` | Publica la imagen de `main` |
| `push` | `tags: ['v*']` | Publica una versión liberada |
| `workflow_run` | `workflows: ['CI']`, `types: [completed]`, `branches: [main]` | Encadena la publicación al CI de `main` |

Los tres eventos comparten la misma política de etiquetas; lo que cambia es la condición de
ejecución del job `imagen` (ver §3.2).

### 3.2 Job `version` — "Resolver versión del despliegue"

Resuelve la versión del proyecto y la expone como *output* del job:

```yaml
outputs:
  version: ${{ steps.version.outputs.version }}
```

Pasos:

1. `actions/checkout@v4`.
2. `actions/setup-java@v4` con `distribution: temurin`, `java-version: '21'` y
   `cache: maven` (mismo entorno que el CI).
3. Paso `Extraer la versión del POM` (`id: version`, `shell: bash`):

   ```bash
   version=$(mvn -B -ntp -q \
     -Dexpression=project.version -DforceStdout help:evaluate)
   echo "version=${version}" >> "$GITHUB_OUTPUT"
   echo "Versión del despliegue: ${version}"
   ```

   `help:evaluate` evalúa una expresión del POM y `-DforceStdout` fuerza a imprimir **solo**
   el valor (sin el `[INFO]` de cabecera del log), de modo que la salida se pueda capturar tal
   cual. `-q` silencia el resto de la salida de Maven. Hoy la expresión `project.version`
   resuelve a `0.0.1-SNAPSHOT`, la `<version>` de [`pom.xml`](../pom.xml).

> **Nota de coherencia:** este job invoca `mvn` del runner, mientras que el CI usa
> `./mvnw`. Para resolver una expresión del POM el resultado es el mismo; si se quisiera
> blindar la versión de Maven, habría que cambiar el workflow (fuera del alcance de este
> documento).

### 3.3 Job `imagen` — "Construir y publicar imagen (GHCR)"

Depende del job anterior y tiene una condición propia:

```yaml
needs: version
if: >
  github.event_name == 'push' ||
  (github.event_name == 'workflow_run' && github.event.workflow_run.conclusion == 'success')
```

Es decir: se ejecuta en cualquier `push` (a `main` o a un tag `v*`), y en `workflow_run`
**solo si el `CI` que lo precedió terminó con `success`**. El paso de build refuerza esa
condición en el propio `push` de la acción:

```yaml
push: ${{ github.event_name != 'workflow_run' || github.event.workflow_run.conclusion == 'success' }}
```

#### Paso a paso

| Paso | Acción | Detalle |
|---|---|---|
| Checkout | `actions/checkout@v4` | Contexto de build = raíz del repo (`context: .`) |
| `Extraer metadatos de Docker` | `docker/metadata-action@v5` | Calcula `tags` y `labels` a partir de `env.IMAGEN` y del evento (ver §3.4) |
| `Configurar QEMU` | `docker/setup-qemu-action@v3` | Soporte multiarquitectura para Buildx |
| `Configurar Docker Buildx` | `docker/setup-buildx-action@v3` | Builder moderno con soporte de secretos y caché remota |
| `Iniciar sesión en GHCR` | `docker/login-action@v3` | `registry: ghcr.io`, `username: ${{ github.actor }}`, `password: ${{ secrets.GITHUB_TOKEN }}` |
| `Construir y publicar (push solo si el CI pasó)` | `docker/build-push-action@v6` | `context: .`, `tags`/`labels` del paso `meta`, caché `type=gha` y el build secret `maven_settings` |

El build no define `platforms`, así que se construye para la arquitectura del runner
(`ubuntu-latest`, `linux/amd64`); QEMU queda disponible si en el futuro se añaden
plataformas.

#### Caché

```yaml
cache-from: type=gha
cache-to: type=gha,mode=max
```

La caché vive en GitHub Actions (no en el registro), con `mode=max` para guardar también las
capas intermedias. Es lo que hace rápido el build repetido de `main`.

#### Secretos de build

```yaml
secrets: |
  maven_settings=${{ secrets.MAVEN_SETTINGS_XML }}
```

El [`Dockerfile`](../Dockerfile) monta ese secreto en las dos fases de Maven con
`--mount=type=secret,id=maven_settings,required=false` y solo lo copia a
`/root/.m2/settings.xml` si existe. Por eso el build funciona sin configurar nada y no
queda capturado en ninguna capa de la imagen.

### 3.4 Matriz de etiquetas

Las genera `docker/metadata-action` sobre `env.IMAGEN`:

| Declaración en `tags:` | Etiqueta resultante | Cuándo se publica |
|---|---|---|
| `type=ref,event=tag` | La propia etiqueta git, p. ej. `v0.8.0` | Solo en eventos `push` de tag `v*` |
| `type=sha,prefix=sha-,format=short` | `sha-<corto>`, p. ej. `sha-9f8116f` | En **cada** build del workflow. Es la etiqueta **inmutable**: identifica un commit concreto |
| `type=raw,value=${{ needs.version.outputs.version }}` | La versión del POM, hoy `0.0.1-SNAPSHOT` | En cada `push` a `main` y en cada tag `v*`. Es la etiqueta que usa `docker-compose.yml` cuando `GHCR_TAG` está vacío |
| `type=raw,value=latest,enable={{is_default_branch}}` | `latest` | Solo en la rama por defecto (`main`) |

Las etiquetas las emite siempre el paso `meta`; si el job corre por un `push`, se publican
todas las aplicables al evento.

### 3.5 Permisos

```yaml
permissions:
  contents: read
  packages: write
```

| Permiso | Por qué se necesita |
|---|---|
| `contents: read` | `actions/checkout` para obtener el código que se construye |
| `packages: write` | Publicar los paquetes (las etiquetas de imagen) en GHCR con el `GITHUB_TOKEN` |

Se declaran a nivel de workflow y son el mínimo para este flujo: no hay `pull-requests`,
`actions` ni `id-token`. Al estar acotados, un step comprometido no puede escribir en el
contenido del repositorio.

## 4. Estrategia de versionado de la imagen

El compose resuelve la imagen así
([`docker-compose.yml`](../docker-compose.yml)):

```
${GHCR_IMAGE:-ghcr.io/ingesoft-ii/matchmaking-microservice}:${GHCR_TAG:-0.0.1-SNAPSHOT}
```

El default de la etiqueta (`0.0.1-SNAPSHOT`) es **la versión del POM**, que es exactamente el
valor que el job `version` publica como `type=raw` en §3.4. Es decir, la cadena CI ↔
despliegue queda cerrada sin tocar ficheros: si se sube la `<version>` del POM, el compose
pasará a pedir esa otra etiqueta en cuanto el workflow la publique.

La cadena completa de resolución, la tabla de etiquetas tal y como las consume Ops, el estado
real del registro y los comandos de actualización (`GHCR_TAG=... docker compose pull`) están
en [`despliegue.md`](despliegue.md), sección *Etiquetas de imagen en GHCR* (paso 4 de esa
guía). Aquí no se repiten.

## 5. Cortar una release

El flujo previsto es de tres pasos y no requiere tocar ningún workflow:

1. **Subir la versión en el POM.** Editar `<version>` en [`pom.xml`](../pom.xml)
   (hoy `0.0.1-SNAPSHOT`) y hacer commit en `main`. Al hacer push, `CI` verifica y
   `docker.yml` publica `latest` + `sha-<corto>` + la nueva versión del POM.
2. **Crear el tag anotado o ligero** sobre ese commit, con el prefijo `v*` que exige el
   disparador:

   ```bash
   git tag v0.9.0
   git push origin v0.9.0
   ```

3. **Comprobar la publicación** en la pestaña *Actions* del workflow `docker.yml`: el job
   `version` imprime `Versión del despliegue: <versión>` y el job `imagen` lista las
   etiquetas empujadas.

Etiquetas resultantes de ese evento:

| Etiqueta | Se publica porque |
|---|---|
| `v0.9.0` | `type=ref,event=tag` — sólo existe en eventos de tag |
| `sha-<corto>` | `type=sha,prefix=sha-,format=short` — siempre |
| `0.0.1-SNAPSHOT` (o la nueva versión) | `type=raw,value=<versión del POM>` |
| `latest` | **No**: `enable={{is_default_branch}}` sólo se activa en pushes a la rama por defecto, no en tags |

Consecuencia práctica: tras cortar una release conviene desplegar fijando `GHCR_TAG=v0.9.0`
(o la etiqueta inmutable `sha-<corto>` correspondiente), y no confiar en `latest`.

## 6. Secretos requeridos

| Nombre | Obligatorio | Uso | Dónde configurarlo |
|---|---|---|---|
| `GITHUB_TOKEN` | No (es automático) | Login en GHCR (`docker/login-action`) con `username: github.actor` y `password: secrets.GITHUB_TOKEN`; publica las etiquetas con el permiso `packages: write` | GitHub lo inyecta en cada ejecución. No hay que crearlo |
| `MAVEN_SETTINGS_XML` | Sí, es **opcional** | Contenido de un `settings.xml` de Maven, pasado al build como secreto `maven_settings` | *Settings → Secrets and variables → Actions* del repositorio. Solo hace falta si el build necesita un repositorio Maven privado; sin definir, `secrets.MAVEN_SETTINGS_XML` queda vacío y el `Dockerfile` ignora el mount (`required=false`) |

El CI (`ci.yml`) no usa secretos de ninguna clase: no necesita credenciales para compilar y
probar.

## 7. Diagnóstico de fallos comunes

| Síntoma | Causa habitual | Qué revisar |
|---|---|---|
| `CI` rojo por test de arquitectura | Una regla de [`HexagonalArchitectureTest`](../src/test/java/com/killerprotocol/matchmaking/architecture/HexagonalArchitectureTest.java) se ha roto (p. ej. `domain` importa Spring) | El log de surefire; las reglas son legibles y señalan la clase y el paquete implicados |
| `docker.yml` no arranca tras un push a `main` | El `workflow_run` que lo dispara tiene conclusión distinta de `success` | La conclusión del `CI` previo; el `if` del job `imagen` no se cumple y el job se salta |
| `denied` o `unauthorized` al publicar | Falta `packages: write` o el token no tiene acceso al paquete | Los `permissions:` del workflow y el estado del paquete `ingesoft-ii/matchmaking-microservice` en GHCR |
| El build falla descargando dependencias | Se requiere un repo privado y no se ha definido el secreto | Crear `MAVEN_SETTINGS_XML`; verificar que el mount `required=false` no está enmascarando un error |
| Las construcciones tardan mucho | Caché `type=gha` perdida o expirada | Que `cache-from/cache-to` sigan activas; GitHub purga la caché por inactividad y por tamaño |
| El compose no encuentra la imagen | La etiqueta pedida no está publicada | `GHCR_TAG` frente a las etiquetas del §3.4; ver el estado real del registro en [`despliegue.md`](despliegue.md) |

---

Documentos relacionados de esta carpeta: [`despliegue.md`](despliegue.md) (Compose,
perfiles e imagen GHCR), [`configuracion.md`](configuracion.md) (variables y secretos de
runtime), [`pruebas.md`](pruebas.md) (suites que ejecuta `verify`) y
[`contribucion.md`](contribucion.md) (qué exige el CI a un pull request).
