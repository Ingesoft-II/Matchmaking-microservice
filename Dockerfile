# =============================================================================
# IMAGEN DEL SERVICIO MATCHMAKING
# =============================================================================
# Build multi-stage con BuildKit.
#
#   build   → eclipse-temurin:21-jdk + Maven: compila y empaqueta el JAR.
#   runtime → eclipse-temurin:21-jre: ejecuta como usuario sin privilegios.
#
# Build local:
#   docker build -t matchmaking-microservice:local .
#
# =============================================================================

# syntax=docker/dockerfile:1

# ---------- Etapa 1: construcción ----------
FROM eclipse-temurin:21-jdk AS build

WORKDIR /app

ARG MAVEN_VERSION=3.9.16
RUN apt-get update \
 && apt-get install -y --no-install-recommends curl \
 && curl -fsSL -o /tmp/maven.tar.gz \
      "https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/${MAVEN_VERSION}/apache-maven-${MAVEN_VERSION}-bin.tar.gz" \
 && tar -xzf /tmp/maven.tar.gz -C /opt \
 && rm /tmp/maven.tar.gz \
 && ln -s "/opt/apache-maven-${MAVEN_VERSION}" /opt/maven \
 && apt-get clean && rm -rf /var/lib/apt/lists/*
ENV PATH="/opt/maven/bin:${PATH}"

COPY pom.xml ./

RUN --mount=type=cache,target=/root/.m2 \
    --mount=type=secret,id=maven_settings,required=false \
    if [ -f /run/secrets/maven_settings ]; then \
      mkdir -p /root/.m2 && cp /run/secrets/maven_settings /root/.m2/settings.xml; \
    fi && \
    mvn -B -ntp dependency:go-offline

COPY src src

RUN --mount=type=cache,target=/root/.m2 \
    --mount=type=secret,id=maven_settings,required=false \
    if [ -f /run/secrets/maven_settings ]; then \
      mkdir -p /root/.m2 && cp /run/secrets/maven_settings /root/.m2/settings.xml; \
    fi && \
    mvn -B -ntp package -DskipTests

# ---------- Etapa 2: ejecución ----------
FROM eclipse-temurin:21-jre AS runtime

WORKDIR /app

RUN useradd --system --uid 1001 app

ARG PORT=8082
ENV PORT=${PORT}

COPY --from=build --chown=app:app /app/target/*.jar app.jar
COPY --chown=app:app docker-entrypoint.sh docker-entrypoint.sh
RUN chmod 555 docker-entrypoint.sh

USER app

EXPOSE ${PORT}

HEALTHCHECK --interval=15s --timeout=5s --start-period=40s --retries=5 \
  CMD wget -qO- http://localhost:${PORT}/actuator/health/readiness || exit 1

ENTRYPOINT ["./docker-entrypoint.sh"]
