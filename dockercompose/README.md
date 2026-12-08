# Deploy Blueberry next to a Camunda cluster (Docker Compose)

## Purpose

`docker-compose-blueberry.yaml` runs **Blueberry as a container next to a Camunda 8.10 cluster** started with Docker Compose, for development and tests.
The cluster is the one of `docker_compose_8_10-ES - backup full.yaml` (folder `c8-docker-official/docker-compose-8.10`): Elasticsearch is the
secondary storage. Blueberry joins the network of the cluster (`camunda_8_10`), so every default value is the address of a service of the cluster:

| Blueberry needs | Default |
|---|---|
| Management API of the cluster | `http://orchestration:9600` |
| REST API of the cluster | `http://orchestration:8080` (user `demo` / `demo`) |
| Elasticsearch (Optimize and Zeebe records) | `http://elasticsearch:9200` |
| Optimize management API | `http://optimize:8092`, repository `camunda` |
| Secondary storage of the cluster | `elasticsearch` |
| Optimize start and stop (restore) | Docker, through `/var/run/docker.sock` |

The file starts alone, but the cluster must be running first: the network `camunda_8_10` is created by the cluster file.
It is not designed for production: the Docker socket gives Blueberry control of the Docker of the machine, and the passwords are the ones of the cluster file.

## The image: nothing to build

**You do not need to build the jar, nor the image.** Each release of the project publishes the Blueberry image on the GitHub packages of
`camunda-community-hub` (the release workflow `.github/workflows/publish-github.package.yaml`):

```
ghcr.io/camunda-community-hub/c8-backup-blueberry:latest
```

Docker Compose downloads it by itself at the first `up` (`pull_policy: always`: the latest image is pulled again at each `up`). To download it
yourself:

```powershell
docker pull ghcr.io/camunda-community-hub/c8-backup-blueberry:latest
```

The image contains the application and its tools (`pg_dump`, `pg_restore`, `docker`), so the machine needs only Docker.
Use a version tag instead of `latest` to stay on a given release (see the packages of the repository).

> `latest` is the **last published release**: a change made in your working copy and not released yet is not in it.
> To run your own code, build the jar (`mvn package -DskipTests`) and use the `build` lines commented in `docker-compose-blueberry.yaml`, with `up -d --build`.

## Deploy

1. Start the cluster (`docker_compose_8_10-ES - backup full.yaml`), then, from the folder `dockercompose` of this project, start Blueberry
   (its own project name, `blueberry`, so that it is not mixed with the project `c-8-10` of the cluster):

```powershell
docker compose -p blueberry -f docker-compose-blueberry.yaml up -d
```

2. Open the UI: <http://localhost:9082>

Follow the logs of Blueberry:

```powershell
docker compose -p blueberry -f docker-compose-blueberry.yaml logs -f blueberry
```

Stop Blueberry (the cluster keeps running):

```powershell
docker compose -p blueberry -f docker-compose-blueberry.yaml down
```

## Change a default

Every value in the `environment` section that has a `${...:-default}` can be set in the environment before the command, for example:

```powershell
$env:BLUEBERRY_RESTORE_EXECUTION = "true"   # allow the restore to delete and restore data
```

Any other value of Blueberry is set the same way: the name of the property in upper case, with `_` for each `.`
(`blueberry.scheduler.backup.cron` is `BLUEBERRY_SCHEDULER_BACKUP_CRON`).

## Use an environment variable file

To keep your values in a file instead of typing them, create the file `blueberry.env` **in the folder of `docker-compose-blueberry.yaml`**.
The file is optional (the compose file reads it only if it exists) and its values win over the `environment` section. One `NAME=value` per line, no quotes,
no `export`:

```
BLUEBERRY_RESTORE_EXECUTION=true
BLUEBERRY_SCHEDULER_BACKUP_ENABLED=true
BLUEBERRY_SCHEDULER_BACKUP_CRON=0 */3 * * *
BLUEBERRY_SCHEDULER_BACKUP_TIMEZONE=America/Los_Angeles
BLUEBERRY_SCHEDULER_PURGE_ENABLED=true
BLUEBERRY_SCHEDULER_PURGE_DELAYRETENTIONPERIOD=P7D
```

Do not commit this file if it contains passwords. Recreate the container to apply a change: `docker compose -p blueberry -f docker-compose-blueberry.yaml up -d`.

**No `-f` at all:** Docker Compose reads a file named `.env` in the current folder for its own settings. With these two lines in `dockercompose/.env`:

```
COMPOSE_FILE=docker-compose-blueberry.yaml
COMPOSE_PROJECT_NAME=blueberry
```

the commands become `docker compose up -d`, `docker compose logs -f blueberry` and `docker compose down`, run from the folder `dockercompose`.

## Use a RDMS cluster

When the secondary storage of the cluster is a database (PostgreSQL or SQL Server) in place of Elasticsearch, start the cluster with the matching file
(for example `docker_compose_8_10-Postgres - GCS - backup full.yaml`), start Blueberry with the same compose file, and give it these values in `blueberry.env`.

For **PostgreSQL**:

```
BLUEBERRY_ORCHESTRATIONCONFIG_SECONDARYSTORAGE_TYPE=rdbms
BLUEBERRY_ORCHESTRATIONCONFIG_SECONDARYSTORAGE_RDBMS_URL=jdbc:postgresql://postgres-secondary:5432/camunda_secondary
BLUEBERRY_ORCHESTRATIONCONFIG_BACKUPCONTINUOUS=true
BLUEBERRY_SECONDARYSTORAGE_BACKUP=true
BLUEBERRY_SECONDARYSTORAGE_POSTGRES_HOST=postgres-secondary
BLUEBERRY_SECONDARYSTORAGE_POSTGRES_PORT=5432
BLUEBERRY_SECONDARYSTORAGE_POSTGRES_DATABASE=camunda_secondary
BLUEBERRY_SECONDARYSTORAGE_POSTGRES_USERNAME=camunda
BLUEBERRY_SECONDARYSTORAGE_POSTGRES_PASSWORD=camunda
BLUEBERRY_SECONDARYSTORAGE_POSTGRES_LOCALDIRECTORY=/tmp/blueberrybackup
BLUEBERRY_SECONDARYSTORAGE_POSTGRES_STORAGEDIRECTORYINCONTAINER=postgres
```

* The database is reached by its **name on the network** (`postgres-secondary:5432`), not by the port published on the machine (5433).
* `pg_dump` and `pg_restore` run **inside** the Blueberry container (PostgreSQL 17 client tools, in the image). They must be the same major version as
  the server: Blueberry fails the rule *Secondary storage* if the versions differ.
* `LOCALDIRECTORY` is a folder inside the container: the dump is written there, moved at once to the container of backups (`STORAGEDIRECTORYINCONTAINER`), then deleted.
  **No volume is needed**: the filesystem of the container is writable, and Blueberry creates the folder at the first backup.
* The container of backups must be reachable by Blueberry. With the GCS bucket of the cluster file:

```
BLUEBERRY_ORCHESTRATIONCONFIG_CONTAINER_CONTAINERTYPE=gcs
BLUEBERRY_ORCHESTRATIONCONFIG_CONTAINER_GCS_BUCKETNAME=<your bucket>
BLUEBERRY_ORCHESTRATIONCONFIG_CONTAINER_GCS_BASEPATH=zeebecontainer
BLUEBERRY_ORCHESTRATIONCONFIG_CONTAINER_GCS_CREDENTIALSFILE=/secrets/gcs-key.json
```

  and mount the key file of the service account, read only, in the `volumes` of `docker-compose-blueberry.yaml`
  (`- "<path of the key file on the machine>:/secrets/gcs-key.json:ro"`).

For **SQL Server**, set `BLUEBERRY_SECONDARYSTORAGE_SQLSERVER_URL`, `_USERNAME`, `_PASSWORD`, `_DATABASE` and `_BACKUPPATH`. The backup file is written by SQL Server,
not by Blueberry: to move it into the bucket, `BLUEBERRY_SECONDARYSTORAGE_SQLSERVER_LOCALDIRECTORY` must be the same folder as `BACKUPPATH`, shared by both
containers. See the section *SQL Server* of `doc/blueberry/README.md`.

## Notes

* Zeebe and Elasticsearch write their backups in the volume `camunda-backup_8_10` of the cluster file.
* With Elasticsearch, Zeebe refuses continuous backups: they are manual (Blueberry starts them, or its scheduler). With a database as the secondary storage, continuous backups are possible.
