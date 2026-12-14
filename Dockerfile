# Backend image. Build: docker build -t couple-movie-backend .
FROM eclipse-temurin:25-jdk-noble AS build
WORKDIR /app

COPY mvnw .
COPY .mvn .mvn
COPY pom.xml .
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline

COPY src src
RUN ./mvnw -B -q package -DskipTests

FROM eclipse-temurin:25-jre-noble
WORKDIR /app

# Run as an unprivileged user (Trivy DS-0002).
RUN groupadd --system app && useradd --system --gid app --no-create-home app
COPY --from=build --chown=app:app /app/target/*.jar app.jar
USER app

# Size the heap from the container memory limit instead of the host.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
EXPOSE 8080

# Liveness/readiness for the platform: GET /actuator/health (public, no details).
ENTRYPOINT ["java", "-jar", "app.jar"]
