# ---- Build Stage ----
FROM maven:3.9.9-eclipse-temurin-17 AS builder
WORKDIR /app
ENV MAVEN_OPTS="-XX:+UseContainerSupport -Xmx320m -XX:MaxMetaspaceSize=160m -XX:+UseSerialGC"

# 1. Copy pom.xml and resolve runtime/compile dependencies (cached layer)
COPY pom.xml .
RUN mvn dependency:resolve -Dmaven.test.skip=true -B

# 2. Copy source code and package production jar (skip compiling/running tests)
COPY src ./src
RUN mvn package -Dmaven.test.skip=true -B

# ---- Runtime Stage ----
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app

# Create non-root user for security
RUN addgroup -S appgroup && adduser -S appuser -G appgroup
USER appuser

# Copy built jar from builder stage
COPY --from=builder /app/target/*.jar app.jar

# Expose backend port
EXPOSE 8080

# Environment variables with sensible defaults
ENV SPRING_PROFILES_ACTIVE=prod
ENV SERVER_PORT=8080
ENV JAVA_TOOL_OPTIONS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=45.0 -XX:InitialRAMPercentage=25.0 -XX:MaxMetaspaceSize=176m -XX:+UseSerialGC -Xss256k -XX:ReservedCodeCacheSize=40m"

ENTRYPOINT ["java", "-jar", "app.jar"]
