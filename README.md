# CoupleMovie - AI-Powered Movie Discovery Platform

CoupleMovie is a modern, full-stack web application designed to solve the problem of content choice overload. 

By combining individual movie preferences, semantic filtering, and a dedicated Couple Space, this platform allows partners and friends to seamlessly discover, match, and track their shared movie-watching journey. The application leverages Retrieval-Augmented Generation (RAG) and semantic vector search to analyze users' tastes and provide hyper-personalized recommendations that satisfy multiple viewers simultaneously.

## Core Features

### The Couple Space
- Partner Linking: Send and accept invitations to connect your account with a partner or friend.
- Mutual Matchmaking: Select movies you want to watch. When both partners select the same film, it results in a Match.
- Shared Watchlists & History: Maintain a synchronized watchlist and track the movies watched together.
- Dual Ratings: Both partners can independently rate a shared movie after watching it.

### AI-Powered Discovery
- Natural Language Search: Skip generic genre filters and utilize semantic search to find movies based on plot, mood, or abstract concepts.
- Conversational RAG Interface: An integrated AI chat assistant (powered by Google Vertex AI Gemini) that reasons about your combined watch history, current mood, and local database to suggest the optimal movie choice.
- Local Embeddings: Text vectorization is performed locally within the Java backend using the all-MiniLM-L6-v2 model via ONNX Runtime, ensuring data privacy and reducing latency.

### Secure & Seamless Experience
- Frictionless Onboarding: Standard Email/Password registration or instant Google OAuth2 login.
- Stateless JWT Security: Robust, scalable Bearer token authentication architecture designed for cloud environments.
- Responsive UI: A glassmorphic interface powered by React and Tailwind CSS, optimized for both mobile and desktop.

## Tech Stack

**Frontend:**
- React 18 + Vite
- Tailwind CSS
- Framer Motion
- React Router DOM
- Axios

**Backend:**
- Java 21 + Spring Boot 3
- Spring AI (Vector Databases, Chat Models)
- Spring Security (OAuth2 Client, JWT)
- Spring Data JPA
- PostgreSQL (with pgvector extension & HNSW indexing)
- Meilisearch (Ultra-fast full-text search)
- ONNX Runtime (Local AI Model Execution)

**Deployment & DevOps:**
- Docker & Docker Compose
- Testcontainers (Integration Testing)
- Google Cloud Run & Cloud SQL

## Getting Started

The easiest way to run the infrastructure locally is by using Docker Compose, which will automatically provision the PostgreSQL database (with pgvector) and the Meilisearch instance.

### Prerequisites
- Docker and Docker Compose installed
- Java JDK 21 (for manual backend execution)
- Node.js 22 (for manual frontend execution)

### Quick Start
1. Navigate to the root directory.
2. Configure your required environment variables for OAuth2 and integrations in your local setup:
   - GOOGLE_CLIENT_ID / GOOGLE_CLIENT_SECRET
   - OMDB_API_KEY
   - `JWT_SECRET` (base64, at least 32 bytes, e.g. `openssl rand -base64 48`), `DATASOURCE_PASSWORD`, `MEILISEARCH_API_KEY`

   These secrets have no defaults: the app refuses to start without them. For local development only,
   `SPRING_PROFILES_ACTIVE=local` supplies clearly fake values. Payments stay disabled (checkout and
   the Stripe webhook answer 503) until `STRIPE_API_KEY`, `STRIPE_PRICE_ID` and `STRIPE_WEBHOOK_SECRET` are all set.
3. Start the database (Postgres 15 with pgvector) and Meilisearch with Docker Compose. Copy `.env.example` to `.env` first if you want other than the fake local defaults:
   ```bash
   docker compose up -d
   ```
   The schema is created by Flyway migrations (`src/main/resources/db/migration`) on first start; Hibernate only validates it.
4. Start the Spring Boot backend:
   ```bash
   SPRING_PROFILES_ACTIVE=local AI_ENABLED=false mvn spring-boot:run
   ```
   Health check: `curl http://localhost:8080/actuator/health` returns `{"status":"UP"}`.
5. In a separate terminal, navigate to the `frontend` directory, install dependencies, and start the development server:
   ```bash
   cd frontend
   npm ci
   npm run dev
   ```

## Contributing
Contributions, issues, and feature requests are welcome.

## License
This project is licensed under the MIT License.
