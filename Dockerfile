FROM eclipse-temurin:27-jdk AS build
WORKDIR /build
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
COPY src/ src/
RUN chmod +x mvnw && ./mvnw -B -ntp clean verify

FROM eclipse-temurin:27-jre
WORKDIR /app
COPY --from=build --chown=10001:10001 /build/target/ms-transfer-limits-1.0.0.jar app.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
