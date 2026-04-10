FROM gradle:8.10-jdk21 AS builder
WORKDIR /workspace/java-api

COPY proto /workspace/proto
COPY java-api/settings.gradle java-api/build.gradle ./
COPY java-api/src ./src

RUN gradle clean bootJar --no-daemon

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=builder /workspace/java-api/build/libs/*.jar app.jar

EXPOSE 8080
CMD ["java", "-jar", "/app/app.jar"]
