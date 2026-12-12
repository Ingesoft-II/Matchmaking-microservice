# F6 · Plantilla de imagen del servicio Matchmaking
# Etapa 1: construir con el JDK completo
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN ./mvnw -B -ntp dependency:go-offline
COPY src src
RUN ./mvnw -B -ntp package -DskipTests

# Etapa 2: ejecutar solo con el JRE, usuario sin privilegios y health check
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --uid 1001 app
ARG PORT=8082
ENV PORT=${PORT}
COPY --from=build /app/target/*.jar app.jar
USER app
EXPOSE ${PORT}
HEALTHCHECK --interval=15s --timeout=3s --start-period=30s --retries=3 \
  CMD wget -qO- http://localhost:${PORT}/actuator/health || exit 1
ENTRYPOINT ["java", "-jar", "app.jar"]
