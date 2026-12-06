# ── Backend LIMTIC (Spring Boot) ─────────────────────────────────────────
# Étape 1 : compilation avec Maven (le dépôt Maven est mis en cache entre deux builds)
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B -DskipTests package && cp target/webapp-*.jar /src/app.jar

# Étape 2 : exécution (JRE seul + Tesseract pour l'OCR des PDF scannés du fonds documentaire)
FROM eclipse-temurin:17-jre
RUN apt-get update \
 && apt-get install -y --no-install-recommends tesseract-ocr tesseract-ocr-fra tesseract-ocr-eng fontconfig curl \
 && rm -rf /var/lib/apt/lists/* \
 && useradd --system --create-home --uid 1001 limtic
WORKDIR /app
COPY --from=build /src/app.jar /app/app.jar
# Base H2, fichiers déposés et index de recherche : tout est dans /app/data (volume)
RUN mkdir -p /app/data && chown -R limtic /app
USER limtic
VOLUME /app/data
EXPOSE 8080
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75"
HEALTHCHECK --interval=30s --timeout=5s --start-period=90s --retries=3 \
  CMD curl -fs http://localhost:8080/api/public/site > /dev/null || exit 1
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
