FROM maven:3.9-eclipse-temurin-11

WORKDIR /app
COPY pom.xml .
COPY testng.xml ./testng.xml
COPY testng-rerun.xml ./testng-rerun.xml
COPY testng-ai-gate.xml ./testng-ai-gate.xml
COPY src ./src
COPY config.properties ./config.properties
# OpenAPI contract (validated on every request) and the AI proposal gate inputs
COPY contract ./contract
COPY ai-proposals ./ai-proposals
COPY docs/quality/artifacts/baseline/operation-coverage.json ./docs/quality/artifacts/baseline/operation-coverage.json

RUN mvn -q -DskipTests clean package

CMD ["mvn", "-q", "test"]
