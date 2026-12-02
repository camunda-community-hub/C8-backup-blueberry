# docker build -t zeebe-cherry:1.0.0 .
FROM eclipse-temurin:25-jdk-alpine
EXPOSE 9081

# pg_dump and pg_restore (PostgreSQL client tools, free software): Blueberry runs them to back up and restore a PostgreSQL secondary storage.
# The path of the tools: blueberry.postgres.pgDump and blueberry.postgres.pgRestore (by default they are searched in the PATH).
RUN apk add --no-cache postgresql-client

COPY target/blueberry-*-exec.jar /blueberry.jar
COPY pom.xml /pom.xml

WORKDIR  /

ENTRYPOINT ["java","-jar","/blueberry.jar"]

