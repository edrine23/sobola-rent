# syntax=docker/dockerfile:1
#
# Multi-stage build. Stage 1 compiles with a full JDK and Maven; stage 2 is the image that
# actually ships: a JRE, our app, a non-root user, and nothing else (no compiler, no source,
# no Maven, no curl). Tests are NOT run here: CI runs them before an image is ever built.
#
#   docker build -t sobola-rent-backend:local .

# ---------- stage 1: build ----------
FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace

# Copy the build definition first and download dependencies in their own layer. Docker caches a
# layer until its inputs change, so editing Java code does not re-download every dependency.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -ntp dependency:go-offline

COPY src/ src/
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -ntp package -DskipTests \
    && cp target/sobola-rent-backend-*.jar app.jar

# Split the fat jar into layers ordered from least to most often changed. Each becomes its own
# image layer, so a code change only ships the small "application" layer (~100 KB), not the
# ~100 MB of libraries.
RUN java -Djarmode=tools -jar app.jar extract --layers --launcher --destination extracted

# ---------- stage 2: runtime ----------
FROM eclipse-temurin:25-jre

# OS security fixes published since the base image was built (the Trivy gate fails on fixed HIGH
# CVEs, e.g. apt CVE-2026-109518 before Temurin republished). The base image also ships Canonical's
# pebble service manager, a Go binary outside apt (so upgrades never patch it) that nothing here
# uses: it is deleted rather than left as Go stdlib CVEs (e.g. CVE-2026-97044). Then a dedicated
# unprivileged user: if the app is ever compromised, the attacker is not root.
RUN apt-get update \
    && DEBIAN_FRONTEND=noninteractive apt-get upgrade -y --no-install-recommends \
    && rm -rf /var/lib/apt/lists/* \
    && rm -f /usr/bin/pebble \
    && groupadd --system --gid 10001 app \
    && useradd --system --uid 10001 --gid app --no-create-home --shell /usr/sbin/nologin app

WORKDIR /app
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./

USER app

# 8080 = API (proxied by Caddy). 8081 = actuator/management (internal only, never published).
EXPOSE 8080 8081

# Container-aware JVM: size the heap from the container's memory limit, not the host's RAM, and
# exit (so Docker restarts us) instead of limping on after an OutOfMemoryError.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError" \
    SPRING_PROFILES_ACTIVE=prod

# The image has no curl/wget (less to exploit), so the probe uses bash's built-in /dev/tcp to
# ask the readiness endpoint on the management port. Only meaningful with the prod profile.
HEALTHCHECK --interval=15s --timeout=5s --start-period=60s --retries=4 \
    CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/8081 \
        && printf "GET /actuator/health/readiness HTTP/1.0\r\nHost: localhost\r\n\r\n" >&3 \
        && grep -q "\"status\":\"UP\"" <&3'

ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
