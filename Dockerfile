# Backend image. Build: docker build -t couple-movie-backend .
FROM eclipse-temurin:21-jdk-noble AS build
WORKDIR /app

COPY mvnw .
COPY .mvn .mvn
COPY pom.xml .
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline

COPY src src
RUN ./mvnw -B -q package -DskipTests -Djacoco.skip=true

FROM eclipse-temurin:21-jre-noble
WORKDIR /app

# Run as an unprivileged user (Trivy DS-0002).
RUN groupadd --system app && useradd --system --gid app --no-create-home app

# IMP-11: the ONNX embedding model (all-MiniLM-L6-v2, 384 dims) is baked in, so startup never downloads it.
# Source: the Spring AI release the app uses (same file as Spring AI's default, so stored vectors stay valid).
# The build fails if the sha256 does not match (git LFS object id of that file). Bump both with spring-ai.version.
ADD --chown=app:app --checksum=sha256:e3dde332c13808c718680e7bf74a574e7e5d06f55bd6e1527e51509dcb8206f3 \
    https://media.githubusercontent.com/media/spring-projects/spring-ai/v1.1.8/models/spring-ai-transformers/src/main/resources/onnx/all-MiniLM-L6-v2/model.onnx \
    /app/models/all-MiniLM-L6-v2/model.onnx
ENV AI_EMBEDDING_MODEL_URI=file:/app/models/all-MiniLM-L6-v2/model.onnx

COPY --from=build --chown=app:app /app/target/*.jar app.jar
USER app

# Native libraries (ONNX Runtime, DJL tokenizers) unpack into writable temp space; the user has no home.
ENV DJL_CACHE_DIR=/tmp/djl \
    SPRING_AI_EMBEDDING_TRANSFORMER_CACHE_DIRECTORY=/tmp/spring-ai-onnx
# Sized for a 2 GiB Cloud Run instance: about 1 GiB heap, the rest for ONNX Runtime native memory,
# metaspace, code cache and thread stacks. Exit on OOM so the platform restarts a clean instance.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50 -XX:InitialRAMPercentage=25 -XX:MaxMetaspaceSize=256m -XX:ReservedCodeCacheSize=128m -Xss512k -XX:+ExitOnOutOfMemoryError"
EXPOSE 8080

# Liveness/readiness for the platform: GET /actuator/health (public, no details).
ENTRYPOINT ["java", "-jar", "app.jar"]
