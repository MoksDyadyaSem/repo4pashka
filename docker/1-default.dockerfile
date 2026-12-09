FROM maven:3.9-eclipse-temurin-21

ARG SERVICE=library-service
WORKDIR /build

COPY . .
RUN mvn -f ${SERVICE}/pom.xml -DskipTests package
RUN cp ${SERVICE}/target/*.jar /app.jar

ENTRYPOINT ["java", "-jar", "/app.jar"]
