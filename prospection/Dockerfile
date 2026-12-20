# Petite app séparée : prospection des hôtels. Construction en deux étapes.
FROM maven:3.9-eclipse-temurin-21 AS construction
WORKDIR /src
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /srv
RUN groupadd --system --gid 10002 prospection && useradd --system --uid 10002 --gid prospection --home /srv prospection \
    && mkdir -p /srv/donnees && chown -R prospection:prospection /srv
COPY --from=construction --chown=prospection:prospection /src/target/prospection.jar app.jar
ENV TZ=Europe/Zurich DOSSIER_DONNEES=/srv/donnees
USER prospection
EXPOSE 8010
ENTRYPOINT ["java", "-jar", "/srv/app.jar"]
