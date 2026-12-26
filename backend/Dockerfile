FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q package -DskipTests

FROM eclipse-temurin:21-jre
RUN useradd --system --no-create-home nexusai \
    && mkdir -p /data/documents && chown nexusai /data/documents
COPY --from=build /app/target/nexusai.jar /app/nexusai.jar
USER nexusai
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/nexusai.jar"]
