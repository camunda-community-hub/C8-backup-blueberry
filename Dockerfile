# docker build -t zeebe-cherry:1.0.0 .
FROM eclipse-temurin:25-jdk-alpine
EXPOSE 9082

# pg_dump and pg_restore (PostgreSQL client tools, free software): Blueberry runs them to back up and restore a PostgreSQL secondary storage.
# The path of the tools: blueberry.secondarystorage.postgres.pgDump and blueberry.secondarystorage.postgres.pgRestore (by default they are searched in the PATH).
# The tools must be the same major version as the PostgreSQL server (17 in the compose files).
# docker-cli: the restore stops and starts Optimize with the docker command (blueberry.cluster.type: docker, the Docker socket is mounted).
RUN apk add --no-cache postgresql17-client docker-cli

COPY target/blueberry-*-exec.jar /blueberry.jar
COPY pom.xml /pom.xml

WORKDIR  /

ENTRYPOINT ["java","-jar","/blueberry.jar"]

