# ------------------------------------------------------------------------------
# PMS Backend Dockerfile (Modular Monolith - Spring Boot 4.1 / Java 21)
# ------------------------------------------------------------------------------
FROM eclipse-temurin:21-jdk-alpine AS builder
WORKDIR /workspace

# Cache Maven dependencies
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw dependency:go-offline -B || true

# Build production JAR
COPY src src
RUN ./mvnw clean package -DskipTests -B

# Runtime Image
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

# Add unprivileged user and persistent attachment directory for security
RUN addgroup -S pmsgroup && adduser -S pmsuser -G pmsgroup \
 && mkdir -p /var/lib/pms/attachments \
 && chown -R pmsuser:pmsgroup /var/lib/pms/attachments
USER pmsuser:pmsgroup

COPY --from=builder /workspace/target/*.jar app.jar

ENV SERVER_PORT=8081
ENV PMS_STORAGE_LOCAL_DIR=/var/lib/pms/attachments
EXPOSE 8081

HEALTHCHECK --interval=15s --timeout=5s --start-period=30s --retries=3 \
  CMD wget -qO- http://localhost:8081/actuator/health/readiness || exit 1

ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]
