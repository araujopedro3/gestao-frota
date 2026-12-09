# Imagem única de produção: o Spring Boot serve a API, o front-end React compilado e os arquivos do PWA.
# Funciona igual no Render e numa VPS Linux. Ajustes de JVM medidos na Fase 1 (docs/fase1-viabilidade.md).

# 1) Front-end
FROM node:24-alpine AS frontend
WORKDIR /app
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-fund --no-audit
COPY frontend/ ./
RUN npm run build

# 2) Back-end com o front-end embutido em /static
FROM eclipse-temurin:24-jdk AS backend
WORKDIR /app
COPY backend/.mvn .mvn
COPY backend/mvnw backend/pom.xml ./
RUN sh ./mvnw -q -B dependency:go-offline
COPY backend/src src
COPY --from=frontend /app/dist src/main/resources/static
# Os testes exigem Docker (Testcontainers) e rodam na CI antes da publicação.
RUN sh ./mvnw -q -B package -DskipTests \
 && java -Djarmode=tools -jar target/gestao-frota.jar extract --destination /app/extraido

# 3) Execução
FROM eclipse-temurin:24-jre
RUN useradd --system --uid 10001 app
COPY --from=backend /app/extraido /app
WORKDIR /app
# CDS: "treino" que sobe o contexto sem banco e grava as classes carregadas. Na Fase 1, reduziu a subida
# com 0,1 CPU de ~120 s para ~46 s. O arquivo só vale para esta mesma imagem (mesmo JDK e mesmo jar).
# No treino não há banco: desliga o Flyway e a validação do esquema pelo Hibernate (só nesta execução).
RUN DB_URL=jdbc:postgresql://localhost:1/treino DB_USERNAME=x DB_PASSWORD=x FLYWAY_ENABLED=false \
    java -XX:ArchiveClassesAtExit=/app/app.jsa -Dspring.context.exit=onRefresh \
      -Dspring.jpa.hibernate.ddl-auto=none \
      -Dspring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false \
      -Dspring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect \
      -jar /app/gestao-frota.jar \
 && chown -R app /app
USER app
ENV TZ=America/Sao_Paulo
ENV JAVA_OPTS="-XX:MaxRAMPercentage=55 -XX:+UseSerialGC -Xss512k -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=48m -XX:MaxMetaspaceSize=128m -XX:+ExitOnOutOfMemoryError"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -XX:SharedArchiveFile=/app/app.jsa -jar /app/gestao-frota.jar"]
