FROM amazoncorretto:21-alpine AS build
LABEL authors="roberto"

WORKDIR /app

COPY ./pom.xml .
COPY ./mvnw .
COPY ./.mvn ./.mvn

RUN chmod +x ./mvnw
RUN ./mvnw dependency:go-offline -B

COPY ./src ./src
RUN ./mvnw clean package -DskipTests -B

# ---- Etapa final (imagen liviana) ----
FROM amazoncorretto:21-alpine

WORKDIR /app

COPY --from=build /app/target/*.jar app.jar

EXPOSE 8086

ENTRYPOINT ["java", "-jar", "app.jar"]
