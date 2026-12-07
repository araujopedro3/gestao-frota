# Dockerfile principal da POC (com CDS). A variante sem CDS está em Dockerfile.sem-cds, para comparação.
# Variante com CDS (Class Data Sharing): um "treino" no build grava as classes já carregadas num arquivo,
# e a JVM reaproveita esse arquivo na subida (menos CPU para carregar/verificar classes).
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN sh ./mvnw -q -B dependency:go-offline
COPY src src
RUN sh ./mvnw -q -B package -DskipTests
RUN java -Djarmode=tools -jar target/poc.jar extract --destination /app/extraido

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 app
COPY --from=build /app/extraido /app
WORKDIR /app
# Treino: sobe o contexto sem banco (Flyway desligado) e sai logo após o refresh, gravando o arquivo CDS.
RUN DB_URL=jdbc:postgresql://localhost:1/x DB_USERNAME=x DB_PASSWORD=x FLYWAY_ENABLED=false \
    java -XX:ArchiveClassesAtExit=/app/app.jsa -Dspring.context.exit=onRefresh -jar /app/poc.jar && chown -R app /app
USER app
ENV TZ=America/Sao_Paulo
ENV JAVA_OPTS="-XX:MaxRAMPercentage=55 -XX:+UseSerialGC -Xss512k -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=48m -XX:MaxMetaspaceSize=128m -XX:+ExitOnOutOfMemoryError"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -XX:SharedArchiveFile=/app/app.jsa -jar /app/poc.jar"]
