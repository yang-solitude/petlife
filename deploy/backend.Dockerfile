FROM maven:3.9.14-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml ./
COPY petlife-common ./petlife-common
COPY petlife-server ./petlife-server
RUN mvn -B -DskipTests package

FROM eclipse-temurin:17-jre-jammy
RUN apt-get update && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*
RUN groupadd --gid 10001 petlife && useradd --uid 10001 --gid petlife --create-home petlife \
    && mkdir -p /app/uploads && chown -R petlife:petlife /app
WORKDIR /app
COPY --from=build --chown=petlife:petlife /build/petlife-server/target/petlife-server-0.1.0-SNAPSHOT.jar app.jar
USER petlife
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
