FROM node:22-bookworm-slim AS web
WORKDIR /build/frontend
COPY frontend/package*.json ./
RUN npm ci --no-fund --no-audit
COPY contracts /build/contracts
COPY frontend/ ./
RUN npm run build

FROM maven:3.9-eclipse-temurin-21 AS app
WORKDIR /build/backend
COPY backend/pom.xml ./
COPY backend/src ./src
COPY --from=web /build/frontend/dist /build/frontend/dist
RUN mvn -B -ntp clean package

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN mkdir -p /app/data && chown 10001:10001 /app/data
COPY --from=app /build/backend/target/qixu-*.jar app.jar
USER 10001:10001
ENV SERVER_ADDRESS=0.0.0.0
EXPOSE 8080
ENTRYPOINT ["java","-jar","app.jar"]
