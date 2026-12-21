FROM maven:3.9-eclipse-temurin-11

WORKDIR /app
COPY pom.xml .
COPY testng.xml ./testng.xml
COPY testng-rerun.xml ./testng-rerun.xml
COPY testng-ai-gate.xml ./testng-ai-gate.xml
COPY src ./src
COPY config.properties ./config.properties
# Read-only copy for the JWT fixtures: they take the sandbox's default demo key from the server source
# (override with JWT_SECRET / -Djwt.secret) instead of keeping a second copy of the key.
COPY server/index.js ./server/index.js
# OpenAPI contract (validated on every request) and the AI proposal gate inputs
COPY contract ./contract
COPY ai-proposals ./ai-proposals
COPY docs/quality/artifacts/baseline/operation-coverage.json ./docs/quality/artifacts/baseline/operation-coverage.json

RUN mvn -q -DskipTests clean package

CMD ["mvn", "-q", "test"]
