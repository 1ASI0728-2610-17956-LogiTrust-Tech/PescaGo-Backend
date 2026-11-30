# ---- build ---------------------------------------------------------------
FROM maven:3.9-eclipse-temurin-17 AS build

WORKDIR /app

COPY pom.xml .
RUN mvn -B -ntp dependency:go-offline

COPY src ./src

# The test suite runs while the image is built, so a broken build never reaches Render.
# Tests use H2 and in-memory adapters: no database, Supabase or Gemini is needed here.
# Emergency escape hatch only: build with --build-arg SKIP_TESTS=true.
ARG SKIP_TESTS=false
RUN mvn -B -ntp package -DskipTests=${SKIP_TESTS}

# ---- runtime -------------------------------------------------------------
FROM eclipse-temurin:17-jre

WORKDIR /app

RUN useradd --system --uid 10001 --no-create-home pescago

COPY --from=build /app/target/pescago-backend-0.0.1-SNAPSHOT.jar app.jar

USER pescago

# Render injects PORT; the app reads it (server.port=${PORT:...}).
EXPOSE 8080

# Keep the heap inside the container's memory limit (Render free instances are small).
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75"

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
