FROM eclipse-temurin:21-jdk AS maven
WORKDIR /workspace
RUN apt-get update && apt-get install -y --no-install-recommends curl unzip \
    && apt-get clean
COPY backend/ backend/

FROM maven AS service-build
ARG SERVICE
RUN sh backend/mvnw -B -ntp -f backend/pom.xml -pl "services/${SERVICE}" -am -DskipTests package \
    && cp backend/services/"${SERVICE}"/target/*-SNAPSHOT.jar /workspace/service.jar

FROM maven AS migrate
COPY database/pom.xml database/pom.xml
COPY database/migrations/ database/migrations/
ENTRYPOINT ["sh", "backend/mvnw", "-B", "-ntp", "-f", "database/pom.xml", "flyway:migrate"]

FROM eclipse-temurin:21-jre-alpine AS service
WORKDIR /app
RUN addgroup -S retail && adduser -S -G retail retail
COPY --from=service-build /workspace/service.jar /app/service.jar
USER retail
ENTRYPOINT ["java", "-jar", "/app/service.jar"]
