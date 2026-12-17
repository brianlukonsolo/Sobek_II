# syntax=docker/dockerfile:1
#
# Sobek II: the web app, or the command line, in a small container.
#
#   docker compose up --build              # web app on http://localhost:8080
#   docker build -t sobek-ii .             # just the image
#   docker run --rm -p 127.0.0.1:8080:8080 sobek-ii
#   docker run --rm sobek-ii --verbose     # the command-line report instead
#
# Build arguments:
#   SKIP_TESTS=true   build without running the test suite (faster, not recommended)

# --- 1. Build and test the jar ------------------------------------------------------------
FROM eclipse-temurin:27-jdk AS build
WORKDIR /src

# The wrapper and pom first, so the Maven download is cached between builds.
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN chmod +x mvnw

COPY src src
# The end-to-end tests run on the sample data and settings.
COPY INPUTS INPUTS
COPY configuration.properties ./
ARG SKIP_TESTS=false
RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -B -ntp verify -DskipTests="${SKIP_TESTS}"

# --- 2. A Java runtime with only the modules the app uses ---------------------------------
# `jdeps --print-module-deps target/sobek-ii.jar` reports java.base and jdk.httpserver.
# One class-data-sharing archive for the default flags makes every start (and health check) quicker.
FROM eclipse-temurin:27-jdk AS runtime
RUN jlink \
      --add-modules java.base,jdk.httpserver \
      --strip-debug \
      --no-man-pages \
      --no-header-files \
      --output /opt/jre \
 && /opt/jre/bin/java -Xshare:dump -Xlog:cds=off -Xlog:cds+heap=off > /dev/null

# --- 3. The image -------------------------------------------------------------------------
FROM debian:trixie-slim

LABEL org.opencontainers.image.title="Sobek II" \
      org.opencontainers.image.description="Time-of-day forex backtester with a web app" \
      org.opencontainers.image.source="https://github.com/brianlukonsolo/Sobek_II"

ENV JAVA_HOME=/opt/jre \
    PATH=/opt/jre/bin:$PATH \
    LANG=C.UTF-8

RUN groupadd --system --gid 10001 sobek \
 && useradd --system --uid 10001 --gid sobek --home-dir /app --no-create-home --shell /usr/sbin/nologin sobek

COPY --from=runtime /opt/jre /opt/jre
WORKDIR /app
# Sample price data and settings, so the image works on its own. Mount your own over them.
COPY INPUTS ./INPUTS
COPY configuration.properties ./
COPY --from=build /src/target/sobek-ii.jar ./sobek-ii.jar

USER sobek:sobek
EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
  CMD ["java", "-XX:TieredStopAtLevel=1", "-XX:-UsePerfData", "-cp", "/app/sobek-ii.jar", "com.brianlukonsolo.web.HealthCheck", "http://127.0.0.1:8080/api/health"]

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-XX:+ExitOnOutOfMemoryError", "-XX:-UsePerfData", "-jar", "/app/sobek-ii.jar"]
CMD ["--serve", "--bind", "0.0.0.0", "--port", "8080"]
