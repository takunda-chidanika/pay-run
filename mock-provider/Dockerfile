# Build from the repository root: docker build -f mock-provider/Dockerfile .
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY . .
RUN --mount=type=cache,target=/root/.m2 sh ./mvnw -q -B -pl mock-provider -am -DskipTests package

FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /src/mock-provider/target/mock-provider.jar app.jar
USER 1000
EXPOSE 8081
# Exec form, so the JVM is PID 1 and receives SIGTERM.
ENTRYPOINT ["java", "-jar", "app.jar"]
