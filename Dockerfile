# Plantilla de imagen del servicio Matchmaking
#
# Multistage:
#   build  → eclipse-temurin:21-jdk
#   runtime→ eclipse-temurin:21-jre
#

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
RUN mvn -B -ntp dependency:go-offline

COPY src src
RUN mvn -B -ntp package -DskipTests

# ---------- Etapa 2: ejecución ----------
FROM eclipse-temurin:21-jre
WORKDIR /app

RUN useradd --system --uid 1001 app

ARG PORT=8082
ENV PORT=${PORT}

COPY --from=build /app/target/*.jar app.jar
USER app
EXPOSE ${PORT}

HEALTHCHECK --interval=15s --timeout=3s --start-period=30s --retries=3 \
  CMD wget -qO- http://localhost:${PORT}/actuator/health/readiness || exit 1

ENTRYPOINT ["java", "-jar", "app.jar"]
