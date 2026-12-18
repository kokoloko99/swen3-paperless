FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY paperless-rest/gradlew ./
COPY paperless-rest/gradle gradle
COPY paperless-batch-worker/build.gradle paperless-batch-worker/settings.gradle ./
COPY paperless-batch-worker/src src
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew && ./gradlew bootJar --no-daemon

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/build/libs/*.jar app.jar
ENTRYPOINT ["java", "-jar", "app.jar"]
