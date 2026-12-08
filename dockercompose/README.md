# Deploy Blueberry with the Camunda cluster (Docker Compose)

## Purpose

This folder deploys **Blueberry in the same Docker Compose project as a Camunda 8.10 cluster**, for development and tests.
Blueberry is a container on the network of the cluster (`camunda_8_10`), so every default value is the address of a service of the cluster:

| Blueberry needs | Default |
|---|---|
| Management API of the cluster | `http://orchestration:9600` |
| REST API of the cluster | `http://orchestration:8080` (user `demo` / `demo`) |
| Elasticsearch (Optimize and Zeebe records) | `http://elasticsearch:9200` |
| Optimize management API | `http://optimize:8092`, repository `camunda` |
| PostgreSQL (secondary storage) | `postgres-secondary:5432`, database `camunda_secondary`, user `camunda` / `camunda` |
| Dump files of PostgreSQL | volume `blueberry-backups_8_10`, mounted on `/backups/postgres` |
| Optimize start and stop (restore) | Docker, through `/var/run/docker.sock` |

The file `docker-compose-blueberry.yaml` is an **addition** to the cluster file: it does not start alone. It uses the network, the volumes and the
services declared in `docker_compose_8_10-Postgres - backup full.yaml` (folder `c8-docker-official/docker-compose-8.10`).
It is not designed for production: the Docker socket gives Blueberry control of the Docker of the machine, and the passwords are the ones of the cluster file.

## Deploy

1. Build the jar (the image is built from it):

```powershell
mvn package -DskipTests
```

2. Start the cluster and Blueberry together, from the folder of the cluster file (use the same project name as the cluster, `c-8-10`):

```powershell
docker compose -p c-8-10 -f "docker_compose_8_10-Postgres - backup full.yaml" -f "C:\dev\intellij\community\C8-backup-blueberry\dockercompose\docker-compose-blueberry.yaml" up -d --build
```

3. Open the UI: <http://localhost:9082>

Follow the logs of Blueberry:

```powershell
docker compose -p c-8-10 -f "docker_compose_8_10-Postgres - backup full.yaml" -f "C:\dev\intellij\community\C8-backup-blueberry\dockercompose\docker-compose-blueberry.yaml" logs -f blueberry
```

Stop everything:

```powershell
docker compose -p c-8-10 -f "docker_compose_8_10-Postgres - backup full.yaml" -f "C:\dev\intellij\community\C8-backup-blueberry\dockercompose\docker-compose-blueberry.yaml" down
```

## Change a default

Every value in the `environment` section that has a `${...:-default}` can be set in the environment (or in the `.env` file of the cluster) before the command, for example:

```powershell
$env:BLUEBERRY_RESTORE_EXECUTION = "true"   # allow the restore to delete and restore data
```

Any other value of Blueberry is set the same way: the name of the property in upper case, with `_` for each `.` (`blueberry.secondarystorage.postgres.host` is `BLUEBERRY_SECONDARYSTORAGE_POSTGRES_HOST`).

## Notes

* PostgreSQL: `pg_dump` and `pg_restore` run **inside** the Blueberry container (PostgreSQL 17 client tools). They must be the same major version as the server:
  the cluster file uses `postgres:17.1`. Blueberry fails the rule *Secondary storage* if the versions differ.
* With Elasticsearch as the secondary storage (file `docker_compose_8_10-ES - backup full.yaml`), set `BLUEBERRY_ORCHESTRATIONCONFIG_SECONDARYSTORAGE_TYPE=elasticsearch`.
* Zeebe and Elasticsearch write their backups in the volume `camunda-backup_8_10` of the cluster file. The backup of PostgreSQL is a file in `blueberry-backups_8_10`.
