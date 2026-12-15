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

# The multilingual ONNX embedding model (paraphrase-multilingual-MiniLM-L12-v2, 384 dims, 50+ languages) is
# baked in, so startup never downloads it. Pinned to an immutable Hugging Face commit; the build fails if a
# file's sha256 differs. CI (.github/workflows/embedding-model.yml) re-checks both sums against Hugging Face
# and runs a cross-lingual smoke test with the real files. To bump: change the revision, run that workflow,
# copy the printed sums, and change AI_EMBEDDING_MODEL_ID so the catalogue is re-embedded (docs/factory/deploy.md).
ARG EMBEDDING_MODEL_REPO=sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2
ARG EMBEDDING_MODEL_REVISION=e8f8c211226b894fcb81acc59f3b34ba3efd5f42
ADD --chown=app:app --checksum=sha256:10f7a088420252b26caf819236ca2c9d2987afd0fc06fec7553b542a5655a05a \
    https://huggingface.co/${EMBEDDING_MODEL_REPO}/resolve/${EMBEDDING_MODEL_REVISION}/onnx/model.onnx \
    /app/models/multilingual-minilm-l12/model.onnx
ADD --chown=app:app --checksum=sha256:0000000000000000000000000000000000000000000000000000000000000000 \
    https://huggingface.co/${EMBEDDING_MODEL_REPO}/resolve/${EMBEDDING_MODEL_REVISION}/tokenizer.json \
    /app/models/multilingual-minilm-l12/tokenizer.json
ENV AI_EMBEDDING_MODEL_URI=file:/app/models/multilingual-minilm-l12/model.onnx \
    AI_EMBEDDING_TOKENIZER_URI=file:/app/models/multilingual-minilm-l12/tokenizer.json \
    AI_EMBEDDING_MODEL_ID=paraphrase-multilingual-MiniLM-L12-v2@${EMBEDDING_MODEL_REVISION}

COPY --from=build --chown=app:app /app/target/*.jar app.jar
USER app

# Native libraries (ONNX Runtime, DJL tokenizers) unpack into writable temp space; the user has no home.
ENV DJL_CACHE_DIR=/tmp/djl \
    SPRING_AI_EMBEDDING_TRANSFORMER_CACHE_DIRECTORY=/tmp/spring-ai-onnx
# Sized for a 2 GiB Cloud Run instance: about 0.8 GiB heap, the rest for ONNX Runtime native memory (the
# multilingual model alone is about 0.5 GiB),
# metaspace, code cache and thread stacks. Exit on OOM so the platform restarts a clean instance.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=40 -XX:InitialRAMPercentage=25 -XX:MaxMetaspaceSize=256m -XX:ReservedCodeCacheSize=128m -Xss512k -XX:+ExitOnOutOfMemoryError"
EXPOSE 8080

# Liveness/readiness for the platform: GET /actuator/health (public, no details).
ENTRYPOINT ["java", "-jar", "app.jar"]
