FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /app
COPY ../../gradlew .
COPY ../../gradle gradle
COPY ../../build.gradle.kts .
COPY ../../settings.gradle.kts .
COPY services/market-data-service services/market-data-service
RUN chmod +x gradlew && ./gradlew :services:market-data-service:bootJar --no-daemon

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /app/services/market-data-service/build/libs/*.jar app.jar
EXPOSE 8085
ENTRYPOINT ["java", "-jar", "app.jar"]
