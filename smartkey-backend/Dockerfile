# syntax=docker/dockerfile:1
#backend image: the jar is built inside docker, the runtime image has only a jre and runs as a normal user
#tests are not run here, the ci pipeline runs mvn clean verify before the image is built

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
COPY src ./src
#the maven repository is cached between builds by buildkit, it never becomes an image layer
#dependency:go-offline is not used: it also resolves a repository declared by a transitive pom that needs login
RUN --mount=type=cache,target=/root/.m2 \
    mvn --batch-mode --no-transfer-progress -DskipTests package \
    && cp target/smartkey-backend-*.jar /build/app.jar

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S smartkey && adduser -S -G smartkey smartkey \
    && mkdir -p /app/data/uploads && chown -R smartkey:smartkey /app
WORKDIR /app
COPY --from=build --chown=smartkey:smartkey /build/app.jar /app/app.jar
#uploaded images live in a volume, every secret comes from the environment at run time
ENV SMARTKEY_MEDIA_STORAGE_PATH=/app/data/uploads
VOLUME ["/app/data"]
USER smartkey
EXPOSE 8080
#the production profile serves actuator on its own port, 8081 is never published
HEALTHCHECK --interval=30s --timeout=5s --start-period=90s --retries=3 \
    CMD wget -q -O /dev/null http://127.0.0.1:${SMARTKEY_MANAGEMENT_PORT:-8081}/actuator/health/liveness || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-XX:+ExitOnOutOfMemoryError", "-jar", "/app/app.jar"]
