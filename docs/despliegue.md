# Despliegue local con Docker

Esta guía documenta los incisos 2(a)–2(d) de la guia prototipo final. Docker Desktop debe estar
instalado y en ejecución. El stack local contiene el backend Matchmaking, Redis como
almacén de tickets/estado y RabbitMQ como broker de eventos. Redis es el almacén de datos
persistente de este microservicio; RabbitMQ no es una base de datos.

## 2(a). Imagen del backend

El [`Dockerfile`](../Dockerfile) usa dos etapas: `build` compila el proyecto Java 21 con
Maven y crea el JAR; `runtime` usa una imagen JRE más pequeña para ejecutarlo. El runtime
crea y utiliza el usuario no privilegiado `app` (UID 1001). Incluye una comprobación HTTP
de readiness.

El [`.dockerignore`](../.dockerignore) excluye `target`, `.git`, archivos de entorno,
secretos, herramientas del IDE y documentación innecesaria del contexto de construcción.
Así se evita copiar información local y se reduce el contexto enviado al daemon.

Para construir la imagen manualmente desde la raíz:

```powershell
docker build -t matchmaking-microservice:local .
```

Compose también construye esta imagen desde el código local con `docker compose up --build`.

## 2(b). Servicios, configuración y persistencia

El [`docker-compose.yml`](../docker-compose.yml) levanta los siguientes contenedores:

| Servicio | Función | Persistencia y salud |
|---|---|---|
| `matchmaking` | API Spring Boot en el puerto 8082 | Espera a que Redis y RabbitMQ estén saludables; readiness HTTP |
| `redis` | Almacén de estado/tickets | Volumen `redis-data`, AOF activado y healthcheck `redis-cli ping` |
| `rabbitmq` | Broker de eventos | Volumen `rabbitmq-data` y healthcheck `rabbitmq-diagnostics ping` |

Los volúmenes nombrados conservan datos al recrear los contenedores. El backend se conecta
a `redis` y `rabbitmq` por esos nombres dentro de la red de Compose. `depends_on` usa
`condition: service_healthy`, por lo que espera la salud de ambos servicios antes de
iniciar el backend.

La configuración de ejemplo está en [`.env.example`](../.env.example). Compose carga
`.env` para interpolar puertos y otras opciones; además, el servicio recibe las variables
mediante `env_file`. El archivo local `.env` está excluido de Git; `.env.example` sí se
versiona y contiene valores exclusivamente de desarrollo. Cambia `INTERNAL_TOKEN` por un
valor local propio antes de compartir el entorno. No uses credenciales reales en el ejemplo.

Variables principales:

| Variable | Propósito | Ejemplo local |
|---|---|---|
| `PORT` | Puerto HTTP del backend | `8082` |
| `INTERNAL_TOKEN` | Token de desarrollo para rutas internas | `dev-internal-token` |
| `SPRING_PROFILES_ACTIVE` | Perfil Spring que activa Redis/RabbitMQ | `compose` |
| `REDIS_HOST`, `REDIS_PORT` | Conexión con Redis en la red Docker | `redis`, `6379` |
| `RABBITMQ_HOST`, `RABBITMQ_PORT` | Conexión con RabbitMQ | `rabbitmq`, `5672` |
| `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD` | Credenciales locales del broker | `guest`, `guest` |

## 2(c). Cliente

El cliente se ejecuta por separado, como en el Prototipo 2, y debe configurarse para usar
`http://localhost:8082` como URL base del backend. Hay que iniciar primero el stack Docker
y después iniciar el cliente según las instrucciones de su propio proyecto. Si el cliente
corre dentro de un emulador o contenedor, debe usarse la dirección del host accesible desde
ese entorno, porque `localhost` puede apuntar al mismo emulador/contenedor.

## 2(d). Verificación desde clon limpio

Desde una carpeta nueva, con Docker Desktop iniciado:

```powershell
git clone <URL-DEL-REPOSITORIO>
cd Matchmaking-microservice
Copy-Item .env.example .env
docker compose up --build
```

El primer arranque descarga las imágenes base y compila el backend, por lo que puede tardar
varios minutos. Espera a que los contenedores estén saludables y verifica el estado:

```powershell
docker compose ps
Invoke-WebRequest http://localhost:8082/actuator/health/readiness
```

Una respuesta HTTP satisfactoria del endpoint de readiness y los servicios `redis`,
`rabbitmq` y `matchmaking` en ejecución confirman el arranque. Para consultar errores:

```powershell
docker compose logs -f
```

Para detener el stack conservando los datos persistidos:

```powershell
docker compose down
```

El cliente web/móvil no forma parte de este Compose; se inicia aparte y consume el backend
en `localhost:8082`. Antes de entregar, repetir exactamente la prueba en una carpeta o
clon limpio y registrar el resultado observado.
