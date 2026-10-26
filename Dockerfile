FROM eclipse-temurin:17-jdk-jammy AS build

WORKDIR /workspace

COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN ./mvnw -B -ntp dependency:go-offline

COPY src/ src/
# Lo lee RdsCaBundleTest, que corre en este package (skipTests no saltea los unitarios).
COPY config/rds/ config/rds/
RUN ./mvnw -B -ntp package -DskipTests

FROM eclipse-temurin:17-jre-jammy

RUN apt-get update \
    && apt-get install --yes --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system spring \
    && useradd --system --gid spring --home-dir /app --shell /usr/sbin/nologin spring

WORKDIR /app

COPY --from=build /workspace/target/identity-service-*.jar app.jar

RUN mkdir -p /app/data/media \
    && chown -R spring:spring /app \
    && install -d -o root -g root -m 755 /app/certs

# CA de RDS de us-east-2, para conectarse a la base con sslmode=verify-full
# (DATABASE_URL con sslrootcert=/app/certs/rds-us-east-2-bundle.pem). Sale de la
# etapa de build: es el mismo archivo que validó RdsCaBundleTest. Va después del
# chown y es de root, de sólo lectura: la app no puede cambiar en qué CA confía.
COPY --from=build --chown=root:root --chmod=444 /workspace/config/rds/us-east-2-bundle.pem /app/certs/rds-us-east-2-bundle.pem

USER spring:spring

EXPOSE 8080

HEALTHCHECK --interval=10s --timeout=5s --start-period=30s --retries=12 \
    CMD curl --fail --silent http://localhost:8080/actuator/health > /dev/null || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
