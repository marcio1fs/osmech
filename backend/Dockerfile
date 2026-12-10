# ── Stage 1: Build ────────────────────────────────────────────────────────────
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
# Baixa dependências em cache separado (rebuild mais rápido)
RUN mvn -B dependency:go-offline -q
COPY src ./src
# Testes rodam no build da imagem: a auditoria de 04/12 apontou que
# -DskipTests escondia regressões em produção.
RUN mvn -B clean package -q

# ── Stage 2: Runtime ──────────────────────────────────────────────────────────
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

# Usuário não-root
RUN addgroup -S osmech && adduser -S osmech -G osmech && mkdir -p /app/logs && chown -R osmech:osmech /app
USER osmech

COPY --chown=osmech:osmech --from=build /build/target/*.jar app.jar

ENV SERVER_PORT=8080
EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=10s --start-period=60s --retries=3 \
  CMD wget -qO- http://localhost:8080/api/actuator/health || exit 1

ENTRYPOINT ["java", \
  "-XX:+UseContainerSupport", \
  "-XX:MaxRAMPercentage=75.0", \
  "-XX:+ExitOnOutOfMemoryError", \
  "-Djava.security.egd=file:/dev/urandom", \
  "-jar", "app.jar"]
