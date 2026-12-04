FROM amazoncorretto:25-alpine AS build
WORKDIR /src
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
COPY src/main/ src/main/
RUN --mount=type=cache,target=/root/.m2,sharing=shared ./mvnw -B -ntp -Dmaven.test.skip=true package

FROM amazoncorretto:25-alpine
WORKDIR /app
COPY --from=build /src/target/*.jar /app/service.jar
ENTRYPOINT ["java", "-jar", "/app/service.jar"]
