# syntax=docker/dockerfile:1
# One Dockerfile for both services; pick the module with --build-arg MODULE=...
#   docker build --build-arg MODULE=search-service -t rag-search .

ARG MODULE=search-service

# ---- Build stage: compile the chosen module (and the common module it depends on) ----
FROM maven:3.9-eclipse-temurin-21 AS build
ARG MODULE
WORKDIR /build
COPY pom.xml .
COPY common/pom.xml common/
COPY news-ingestion-service/pom.xml news-ingestion-service/
COPY search-service/pom.xml search-service/
COPY common/src common/src
COPY ${MODULE}/src ${MODULE}/src
# The cache mount keeps downloaded dependencies between builds.
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -pl ${MODULE} -am package -DskipTests \
 && cp ${MODULE}/target/${MODULE}-*.jar /build/app.jar

# ---- Runtime stage: JRE only, non-root user ----
FROM eclipse-temurin:21-jre
# The base image ships a non-root "ubuntu" user with uid 1000, which usually matches the
# host user, so files written to bind-mounted folders (data/metrics.json) stay editable.
RUN mkdir -p /app/data /app/config && chown -R 1000:1000 /app
WORKDIR /app
COPY --from=build --chown=1000:1000 /build/app.jar app.jar
USER 1000
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75"
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
