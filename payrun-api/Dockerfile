# Build from the repository root: docker build -f payrun-api/Dockerfile .
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY . .
RUN --mount=type=cache,target=/root/.m2 sh ./mvnw -q -B -pl payrun-api -am -DskipTests package

# A JDK, not a JRE: the labs need jcmd and JFR inside the container.
FROM eclipse-temurin:25-jdk
WORKDIR /app
COPY --from=build /src/payrun-api/target/payrun-api.jar app.jar
USER 1000
EXPOSE 8080
# Exec form, so the JVM is PID 1 and receives SIGTERM.
ENTRYPOINT ["java", "-jar", "app.jar"]
