# V3 : application Java (Spring Boot). Construction en deux étapes.
FROM maven:3.9-eclipse-temurin-21 AS construction
WORKDIR /src
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /srv
COPY --from=construction /src/target/tri-documents.jar app.jar
ENV TZ=Europe/Zurich
EXPOSE 8000
ENTRYPOINT ["java", "-jar", "/srv/app.jar"]
