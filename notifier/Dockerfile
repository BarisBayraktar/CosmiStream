# CosmiStream notifier container image.
# Build from the repository root:   docker build -t cosmistream-notifier notifier
# The module has no third-party dependencies, so the build stage uses plain javac/jar (no Gradle).

FROM eclipse-temurin:17-jdk AS build
WORKDIR /src
COPY src/main/java ./src/main/java
ARG VERSION=dev
RUN set -eux; \
    mkdir -p out; \
    find src/main/java -name '*.java' > sources.txt; \
    javac --release 17 -encoding UTF-8 -d out @sources.txt; \
    printf 'Main-Class: app.cosmistream.notifier.Main\nImplementation-Title: CosmiStream Notifier\nImplementation-Version: %s\n' "$VERSION" > manifest.txt; \
    jar --create --file cosmistream-notifier.jar --manifest manifest.txt -C out .

FROM eclipse-temurin:17-jre
RUN set -eux; \
    groupadd --system --gid 10001 notifier; \
    useradd --system --uid 10001 --gid notifier --home-dir /nonexistent --no-create-home --shell /usr/sbin/nologin notifier; \
    mkdir -p /data /app; \
    chown notifier:notifier /data; \
    chmod 700 /data
COPY --from=build /src/cosmistream-notifier.jar /app/cosmistream-notifier.jar
ENV NOTIFIER_DATA_DIR=/data \
    NOTIFIER_BIND=0.0.0.0 \
    NOTIFIER_PORT=8080
VOLUME ["/data"]
EXPOSE 8080
USER 10001:10001
# Extra JVM flags can be passed with JAVA_TOOL_OPTIONS.
ENTRYPOINT ["java", "-XX:+UseSerialGC", "-XX:MaxRAMPercentage=75", "-jar", "/app/cosmistream-notifier.jar"]
