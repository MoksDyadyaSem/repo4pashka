FROM maven:3.9-eclipse-temurin-21 AS builder

ARG SERVICE=library-service
WORKDIR /build

COPY . .
RUN mvn -f ${SERVICE}/pom.xml -DskipTests package
RUN cp ${SERVICE}/target/*.jar /app.jar

FROM eclipse-temurin:21-jre-jammy

WORKDIR /app
COPY --from=builder /app.jar app.jar

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
