#!/bin/sh
set -e

# INTERNAL_TOKEN: token compartido con el API Gateway para /internal/**.
if [ -z "${INTERNAL_TOKEN}" ]; then
    echo "[matchmaking] ERROR: la variable INTERNAL_TOKEN no está definida." >&2
    echo "[matchmaking]        Crea env.properties a partir de env.properties.example" >&2
    echo "[matchmaking]        y define INTERNAL_TOKEN antes de levantar el stack." >&2
    exit 1
fi

# Spring Boot los resuelve con sus defaults (PORT=8082, perfil por defecto).
exec java ${JAVA_OPTS:-} -jar /app/app.jar