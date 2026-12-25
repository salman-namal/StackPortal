FROM maven:3.9.11-eclipse-temurin-25 AS build
WORKDIR /build
COPY pom.xml ./
RUN mvn -B -Djava.version=25 -DskipTests dependency:go-offline
COPY src ./src
RUN mvn -B -Djava.version=25 -DskipTests package && cp target/stack-portal-backend-0.0.1-SNAPSHOT.jar /build/app.jar

FROM eclipse-temurin:25-jre
WORKDIR /app
RUN groupadd --system app && useradd --system --gid app --home-dir /app app && chown app:app /app
COPY --from=build --chown=app:app /build/app.jar /app/app.jar
USER app
ENV JAVA_TOOL_OPTIONS="-Xmx256m"
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
