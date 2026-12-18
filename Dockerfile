# V3 : application Java (Spring Boot). Construction en deux étapes.
FROM maven:3.9-eclipse-temurin-21 AS construction
WORKDIR /src
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /srv
# l'application ne tourne pas en root
RUN groupadd --system --gid 10001 hotel && useradd --system --uid 10001 --gid hotel --home /srv hotel \
    && mkdir -p /srv/documents && chown -R hotel:hotel /srv
COPY --from=construction --chown=hotel:hotel /src/target/tri-documents.jar app.jar
COPY --chmod=755 demarrer.sh /usr/local/bin/demarrer.sh
ENV TZ=Europe/Zurich
# le conteneur démarre en root uniquement pour corriger les droits de /srv/documents,
# puis demarrer.sh lance Java sous l'utilisateur « hotel »
EXPOSE 8000
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
  CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8000 || exit 1"]
ENTRYPOINT ["/usr/local/bin/demarrer.sh"]
