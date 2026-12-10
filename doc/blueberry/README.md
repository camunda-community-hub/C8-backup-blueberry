# Blueberry application

Blueberry backs up and restores a Camunda 8 cluster (Zeebe, Operate, Tasklist, Optimize) from a web page, using the APIs of the cluster.

1. [Quick start](#1-quick-start)
2. [Concepts](#2-concepts): [process](#21-process), [validate the configuration](#22-validate-the-configuration), [secondary storage](#23-secondary-storage)
3. [Container](#3-container)
4. [Blueberry user interface](#4-blueberry-user-interface)
5. [Configuration](#5-configuration)

# 1. Quick start

The Blueberry application is available as an image, and can be deployed with Kubernetes.
A Kubernetes file is in the `k8s` folder.

Start it:

```shell
cd k8s
kubectl create -f blueberry.yaml
```

Stop it:

```shell
cd k8s
kubectl delete -f blueberry.yaml
```

The application listens on port 9082. A simple way to reach it is to forward the port to your PC:

```shell
kubectl port-forward svc/blueberry-service 9082:9082 -n camunda
```

The application is then available at `http://localhost:9082`.

Then open the **Validation** page (see [4.6](#46-validation-page)): it checks the configuration, and the **Configure** button creates what is missing.

# 2. Concepts

## 2.1 Process

Blueberry automates the backup and the restore of a Camunda cluster. The data is saved in a [container](#3-container): a Google Cloud
Storage bucket, an S3 bucket, an Azure container, or a shared directory.

A backup is made of these parts:

* **Zeebe** (the primary storage): the data of the partitions.
* **The secondary storage**: the data used by Operate and Tasklist. It is Elasticsearch, OpenSearch or a database such as PostgreSQL
  (see [secondary storage](#23-secondary-storage)).
* **The Zeebe records**, needed by Optimize. They are stored in Elasticsearch or OpenSearch. Absent if Optimize is not in the cluster.
* **Optimize**, stored in Elasticsearch or OpenSearch. Absent if Optimize is not in the cluster.

Blueberry automates the steps by calling the APIs. For example, to create a backup, the first step is to pause the exporting of Zeebe through
its API, and Blueberry does it.

* If the secondary storage is Elasticsearch, Zeebe asks Elasticsearch to run its backup (a snapshot).
* If the secondary storage is a database, the cluster does not back it up: it must be done outside of the cluster procedure.
  **Blueberry runs this backup** (PostgreSQL, SQL Server), and stores the dump in the container. For that, Blueberry needs read/write
  access to the container.

Blueberry reads the configuration of the cluster in one of two ways:

* **The actuator of the orchestration cluster.** Blueberry reads the configuration of the cluster, except the credentials (the password of
  the database, the keys of the container): these must be given to Blueberry directly.
* **The parameters of Blueberry**: every value is given (duplicated) in the configuration of Blueberry.

The actuator is tried first; the parameters are used when it does not answer or does not give the value.

## 2.2 Validate the configuration

Blueberry checks that the configuration is correct, and can create what is missing.

For example, Elasticsearch needs a **repository**, linked to the container where the data is saved. When Zeebe asks Elasticsearch for a
backup, it gives the name of the repository, and Elasticsearch knows where to write. The repository named in the configuration of Zeebe must
exist in Elasticsearch: Blueberry checks that it exists and, if it does not, creates it from the definition of the container.

The same logic applies to the folder where Blueberry stores the dump of a database in the container: Blueberry checks that it exists, creates
it on request, and checks that it can write in it.

The checks are grouped in **rules** (one per component) and run from the [Validation page](#46-validation-page): **Check** changes nothing,
**Configure** creates what is missing.

## 2.3 Secondary storage

The secondary storage is used by Operate, Tasklist and Optimize. It is Elasticsearch, OpenSearch or a database such as PostgreSQL.

* With Elasticsearch or OpenSearch, the backup is done by the secondary storage itself: Zeebe calls the API of Elasticsearch to create a
  snapshot, which is stored in the container.
* With a database, the backup is done by the database tools. Zeebe does not know how to do it, so it must be done outside of Zeebe.
  Blueberry can do it, if it has access to the database and to the container.

Blueberry detects the type of secondary storage through the actuator, or through its own configuration.
`blueberry.orchestrationConfig.secondaryStorage` gives it when Blueberry can't detect it on the cluster.

| Value           | Backup                                                                                                    | Restore                                      |
|-----------------|-----------------------------------------------------------------------------------------------------------|----------------------------------------------|
| `elasticsearch` | History backup (`POST /v2/backups/history`), then the snapshot of the Zeebe records. Done by the cluster. | Delete the indices, restore the snapshots    |
| `postgres`      | `pg_dump` (custom format) in a local directory, then the file is moved to the container                   | The file is copied back, then `pg_restore`   |
| `sqlserver`     | `BACKUP DATABASE` (T-SQL, by JDBC)                                                                        | `RESTORE DATABASE ... WITH REPLACE`          |

```yaml
blueberry:
  orchestrationConfig:
    secondaryStorage:
      # CAMUNDA_DATA_SECONDARYSTORAGE_TYPE
      type: rdbms
      rdbms:
        # CAMUNDA_DATA_SECONDARYSTORAGE_RDBMS_URL
        url: "jdbc:postgresql://postgres-secondary:5432/camunda_secondary"
```

With the type `rdbms` and the URL, Blueberry identifies the database (here PostgreSQL). The additional information about the secondary
storage (how to reach the database from Blueberry, where the files go) is in the `secondarystorage` section of the YAML.

### Elasticsearch

No backup operation is needed from Blueberry: the orchestration cluster runs the backup and the restore. Blueberry checks that the snapshot
repositories exist, and creates them (**Configure**).

### PostgreSQL

PostgreSQL has no SQL command to back up, list or restore. Blueberry runs the native tools `pg_dump` and `pg_restore`. They must be installed
where Blueberry runs (the Docker image of Blueberry, or the package `postgresql-client`), in the **same major version as the server**: a dump or
a restore with another major version fails.

* **Backup.** `pg_dump` writes `camunda_{backupId}.dump` in `localDirectory`, a directory of the machine where Blueberry runs. When the dump is
  complete, Blueberry copies it into the folder `storageDirectoryInContainer` of the [container](#3-container). The local file is deleted **only if the
  copy succeeded**; if the copy fails, the local file stays and the backup is in error. This needs read/write access to the container.
* **List.** The backups are the files of the folder `storageDirectoryInContainer` of the container.
* **Keep the dump where it is (`moveInContainer: false`).** By default (`moveInContainer: true`) the dump is moved into the container, as above.
  With `moveInContainer: false` Blueberry does not use the container for the database: the dump stays in `localDirectory`, the list is the files
  `camunda_{backupId}.dump` of that directory, the restore reads the file from it (and does not delete it afterwards), and the purge deletes it
  there. `storageDirectoryInContainer` is then not needed and the rule *Secondary storage* does not check the folder of the container (SecSto.10 and
  SecSto.11). Mount `localDirectory` on a volume that survives the restart of Blueberry, else the backups are lost with it.
* **Restore.** Blueberry copies the file from the container to `localDirectory`, runs
  `pg_restore --clean --if-exists --single-transaction`, then deletes the local copy. The restore is done in one transaction: when it fails,
  the database is unchanged.
* **Purge.** The file is deleted from the container.

The password is given to the tools through the environment variable `PGPASSWORD`, never on the command line.

```yaml
blueberry:
  secondarystorage:
    # If true, Blueberry runs the backup of the secondary storage. If false, it does not.
    # If false, CONTINUOUS must be set in the engine, else the restore will not be consistent.
    # It can be false even if Blueberry could manage the secondary storage (Elasticsearch, PostgreSQL): the backup is then managed elsewhere.
    backup: true

    # What pg_dump and pg_restore need. Blueberry runs them from ITS machine, with these values only, never the ones of the cluster.
    # The JDBC url of the cluster (jdbc:postgresql://postgres-secondary:5432/camunda_secondary) is an address INSIDE Docker.
    # From Blueberry, the database is the port published by the compose file: 127.0.0.1:5433 -> 5432.
    postgres:
      host: localhost
      port: 5433
      database: camunda_secondary
      username: camunda
      password: camunda
      # Where pg_dump writes the file, on the machine of Blueberry. The file is then moved into the container, in the folder storageDirectoryInContainer
      localDirectory: "C:/temp/blueberrybackup"
      storageDirectoryInContainer: postgres
      # true (default): the dump is moved into the container. false: it stays in localDirectory (storageDirectoryInContainer is then not used)
      moveInContainer: true
      # The tools, when they are not in the PATH. Without these two variables Blueberry runs "pg_dump" and "pg_restore"
      pgDump: C:/Program Files/PostgreSQL/17/bin/pg_dump.exe
      pgRestore: C:/Program Files/PostgreSQL/17/bin/pg_restore.exe
```

**Which PostgreSQL version do the tools have?** The Docker image of Blueberry installs `postgresql17-client` (see the `Dockerfile`, the line
`RUN apk add --no-cache postgresql17-client docker-cli`). To use another version, change the package in that line (for example
`postgresql16-client`) and build the image again. The Validation page compares the version of each tool with the version of the server and
fails if the major versions differ. When Blueberry runs outside the image, `pgDump` and `pgRestore` give the full path of the tools.

### SQL Server

SQL Server has native backup commands in T-SQL, so Blueberry drives the whole cycle through JDBC:

* **Backup.** `BACKUP DATABASE ... TO DISK/URL` makes a full backup named `camunda_{backupId}`. The **SQL Server itself** writes the file, in
  `backupPath`: a path on the server (for example `/var/opt/mssql/backup`), or a storage URL.
* **List.** Without a local directory: the backup history of SQL Server (`msdb.dbo.backupset`).
* **Restore.** `ALTER DATABASE ... SET SINGLE_USER`, then `RESTORE DATABASE ... WITH REPLACE, RECOVERY`, then `MULTI_USER`. It is destructive:
  the cluster must be stopped.

```yaml
blueberry:
  secondarystorage:
    sqlserver:
      url: jdbc:sqlserver://host:1433;encrypt=true;trustServerCertificate=true
      username: sa
      password: ...
      database: camunda
      backupPath: /var/opt/mssql/backup   # a path on the SQL Server
      localDirectory: ""                  # optional, see below
      storageDirectory: sqlserver         # the folder of the container (used when localDirectory is set)
      moveInContainer: true               # false: the file stays in backupPath, even if localDirectory is set (mode 1)
```

Blueberry does not call an external tool (like `pg_dump`): it sends T-SQL statements through the JDBC connection. The backup file is written by
the **SQL Server process**, on **its own file system**. This is why two modes exist.

#### Mode 1: keep the backup inside SQL Server (`localDirectory` empty)

The file stays where SQL Server wrote it (`backupPath`). Nothing else is needed.

* The list of backups comes from the history of SQL Server (`msdb.dbo.backupset`).
* The restore reads the file in `backupPath`.
* **The purge refuses to delete the file** (error 501): Blueberry can't reach it. Clean the folder yourself.
* The backup is **not** in the bucket (GCS / S3 / Azure) with the Zeebe and Elasticsearch/OpenSearch backups: if the SQL Server disk is lost, the
  backup is lost too.

#### Mode 2: move the backup into the same bucket as the other backups (`localDirectory` set)

Blueberry copies the file into the Container (`storageDirectory` folder), so the backup of the database lives next to the backup of Zeebe and of
the exporters, is listed from the container, and is purged with them.

SQL Server and Blueberry are two different processes, often in two containers or two pods. The same folder is seen by each of them with its
**own path**:

| Parameter          | Who uses it                                                       | Meaning                                                                    |
|--------------------|-------------------------------------------------------------------|----------------------------------------------------------------------------|
| `backupPath`       | sent to SQL Server in `BACKUP DATABASE ... TO DISK = N'<backupPath>/camunda_<id>.bak'` | The path **as SQL Server sees it** (inside the SQL Server container) |
| `localDirectory`   | Blueberry, to read/write the file                                 | The **same folder, as Blueberry sees it** (inside the Blueberry container) |
| `storageDirectory` | Blueberry, in the Container                                       | The folder of the bucket where the file is stored                          |

The two paths can be different, but they must point to the **same physical folder**: a volume shared by both.

`moveInContainer` (default `true`) switches the mode 2 off without removing `localDirectory`: with `moveInContainer: false` the file stays in
`backupPath` as in the mode 1, and the container is not used for SQL Server.

Procedure for a backup:

1. Blueberry runs `BACKUP DATABASE [camunda] TO DISK = N'<backupPath>/camunda_<backupId>.bak' WITH INIT, CHECKSUM`.
2. SQL Server writes the file `camunda_<backupId>.bak` in `backupPath` (in its container).
3. Because of the shared volume, the file appears in `localDirectory` in the Blueberry container.
4. Blueberry copies the file to `<storageDirectory>/` in the bucket, then deletes the local file (only after the copy succeeded).

Procedure for a restore (the cluster must be stopped):

1. Blueberry copies `<storageDirectory>/camunda_<backupId>.bak` from the bucket to `localDirectory` (visible by SQL Server in `backupPath`).
2. `ALTER DATABASE [camunda] SET SINGLE_USER WITH ROLLBACK IMMEDIATE`, then
   `RESTORE DATABASE [camunda] FROM DISK = N'<backupPath>/camunda_<backupId>.bak' WITH REPLACE, RECOVERY`, then `MULTI_USER`.
3. The local file is deleted.

Checklist:

* The folder must be **writable by SQL Server**. In the official image SQL Server runs as the user `mssql` (uid/gid `10001`).
* The folder must be **readable and writable by Blueberry** (it reads the file and deletes it after the copy; for a restore it writes it).
* Use a dedicated folder, with free space for one full backup.
* If Blueberry can't see the file, the backup fails with: `The backup file ... is not visible from Blueberry: localDirectory must be the
  directory of Blueberry where backupPath ...`. The shared volume is thus checked at the first backup.

##### Example with Docker (Blueberry in its own container)

This is the compose file `docker_compose_8_10-SQLServer - GCS - backup full.yaml` (service `mssql-secondary`, network `camunda_8_10`), where the
folder `./mssql-backup` is already mounted in SQL Server. Run Blueberry in a container of the same compose file, mounting the same folder.

```yaml
services:
  mssql-secondary:
    # ... as in the compose file
    volumes:
      - mssql-secondary_8_10:/var/opt/mssql
      - ./mssql-backup:/var/opt/mssql/backup      # backupPath: seen by SQL Server

  blueberry:
    container_name: blueberry_8_10
    image: blueberry:2.0
    ports:
      - "127.0.0.1:9082:9082"                      # the port of Blueberry (server.port)
    environment:
      # Inside Docker the services are reached by their name, not by localhost
      BLUEBERRY_ZEEBEACTUATORURL: http://orchestration:9600
      BLUEBERRY_ELASTICSEARCHURL: http://elasticsearch:9200
      BLUEBERRY_SECONDARYSTORAGE_SQLSERVER_URL: "jdbc:sqlserver://mssql-secondary:1433;encrypt=false"
      BLUEBERRY_SECONDARYSTORAGE_SQLSERVER_USERNAME: sa
      BLUEBERRY_SECONDARYSTORAGE_SQLSERVER_PASSWORD: Camunda123!
      BLUEBERRY_SECONDARYSTORAGE_SQLSERVER_DATABASE: camunda_secondary
      BLUEBERRY_SECONDARYSTORAGE_SQLSERVER_BACKUPPATH: /var/opt/mssql/backup   # sent to SQL Server
      BLUEBERRY_SECONDARYSTORAGE_SQLSERVER_LOCALDIRECTORY: /backup             # the same folder, seen by Blueberry
      BLUEBERRY_SECONDARYSTORAGE_SQLSERVER_STORAGEDIRECTORY: sqlserver
    volumes:
      - ./mssql-backup:/backup                     # localDirectory: seen by Blueberry
    networks:
      - camunda_8_10
    depends_on:
      mssql-secondary:
        condition: service_healthy
```

The service names and ports (`orchestration`, `elasticsearch`) must be the ones of your compose file; the GCS credentials and the other
Blueberry parameters are configured as usual.

When Blueberry runs **on the machine** (IDE, jar), as in `application-88sqlserverpy.yaml`, there is no Blueberry container: SQL Server is
reached on `localhost:1433` and `localDirectory` is the host path of the bind mount:

```yaml
blueberry:
  secondarystorage:
    sqlserver:
      url: "jdbc:sqlserver://localhost:1433;encrypt=false"
      database: camunda_secondary
      backupPath: /var/opt/mssql/backup                                              # inside the SQL Server container
      localDirectory: "C:/Camunda/c8-docker-official/docker-compose-8.10/mssql-backup"  # ./mssql-backup, seen from the machine
      storageDirectory: sqlserver
```

A bind mount keeps the rights of the host folder. If SQL Server can't write (`Operating system error 5 (Access is denied)`), give the folder
to the user `mssql` once: `docker exec -u 0 mssql-secondary_8_10 chown -R mssql:root /var/opt/mssql/backup`. With a named volume instead of
a bind mount, Docker creates the folder owned by root, the same fix applies.

##### Example with Kubernetes

In Kubernetes a volume is requested by a **PersistentVolumeClaim (PVC)** and mounted by a pod. Yes: the same PVC must be given to both pods, but
**a PVC can be shared by several pods only if its access mode allows it**:

| Access mode        | Meaning                                                                | Shared by the SQL Server pod and the Blueberry pod?                                                      |
|--------------------|------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------|
| `ReadWriteMany`    | mounted read/write by many nodes                                       | **Yes**, anywhere. Needs a storage class with RWX: NFS, Azure Files, AWS EFS, GCP Filestore, CephFS       |
| `ReadWriteOnce`    | mounted read/write by **one node** (pods of the same node can share it) | Only if both pods run on the **same node** (`podAffinity`). Typical of block disks (GCE PD, EBS, Azure Disk) |
| `ReadWriteOncePod` | one pod only                                                           | **No**                                                                                                   |

Three ways to share the folder:

1. **Same pod: Blueberry as a sidecar of the SQL Server pod.** All the containers of a pod share its volumes: an `emptyDir` (the file is deleted
   after the copy) or an RWO PVC is enough, with no scheduling constraint. Simple, but Blueberry is tied to the SQL Server pod.
2. **Two pods, a `ReadWriteMany` PVC** (recommended when SQL Server and Blueberry are separate deployments).
3. **Two pods, an RWO PVC**, with a `podAffinity` forcing the Blueberry pod on the node of the SQL Server pod.

Example of the option 2:

```yaml
apiVersion: v1
kind: PersistentVolumeClaim
metadata:
  name: mssql-backup
spec:
  accessModes: [ReadWriteMany]
  storageClassName: azurefile-csi        # a class supporting RWX: nfs, efs-sc, filestore...
  resources:
    requests:
      storage: 50Gi                      # more than one backup
---
apiVersion: apps/v1
kind: StatefulSet
metadata:
  name: mssql
spec:
  serviceName: mssql
  replicas: 1
  selector:
    matchLabels: {app: mssql}
  template:
    metadata:
      labels: {app: mssql}
    spec:
      securityContext:
        fsGroup: 10001                   # the volume is writable by the group of the user mssql
      containers:
        - name: mssql
          image: mcr.microsoft.com/mssql/server:2022-latest
          env:
            - {name: ACCEPT_EULA, value: "Y"}
            - name: MSSQL_SA_PASSWORD
              valueFrom: {secretKeyRef: {name: mssql, key: sa-password}}
          volumeMounts:
            - {name: backup, mountPath: /var/opt/mssql/backup}   # backupPath
      volumes:
        - name: backup
          persistentVolumeClaim: {claimName: mssql-backup}
---
apiVersion: apps/v1
kind: Deployment
metadata:
  name: blueberry
spec:
  replicas: 1
  selector:
    matchLabels: {app: blueberry}
  template:
    metadata:
      labels: {app: blueberry}
    spec:
      securityContext:
        fsGroup: 10001                   # Blueberry must read/write the files written by mssql
      containers:
        - name: blueberry
          image: blueberry:2.0
          env:
            - {name: BLUEBERRY_SECONDARYSTORAGE_SQLSERVER_URL, value: "jdbc:sqlserver://mssql:1433;encrypt=true;trustServerCertificate=true"}
            - {name: BLUEBERRY_SECONDARYSTORAGE_SQLSERVER_USERNAME, value: sa}
            - name: BLUEBERRY_SECONDARYSTORAGE_SQLSERVER_PASSWORD
              valueFrom: {secretKeyRef: {name: mssql, key: sa-password}}
            - {name: BLUEBERRY_SECONDARYSTORAGE_SQLSERVER_DATABASE, value: camunda}
            - {name: BLUEBERRY_SECONDARYSTORAGE_SQLSERVER_BACKUPPATH, value: /var/opt/mssql/backup}   # sent to SQL Server
            - {name: BLUEBERRY_SECONDARYSTORAGE_SQLSERVER_LOCALDIRECTORY, value: /backup}             # same PVC, seen by Blueberry
            - {name: BLUEBERRY_SECONDARYSTORAGE_SQLSERVER_STORAGEDIRECTORY, value: sqlserver}
          volumeMounts:
            - {name: backup, mountPath: /backup}
      volumes:
        - name: backup
          persistentVolumeClaim: {claimName: mssql-backup}
```

Points of attention:

* `backupPath` is the **mount path in the SQL Server pod**, `localDirectory` is the **mount path in the Blueberry pod**: same PVC, two paths.
* With an RWO PVC (option 3), add to the Blueberry pod `affinity.podAffinity.requiredDuringSchedulingIgnoredDuringExecution` with
  `labelSelector: {app: mssql}` and `topologyKey: kubernetes.io/hostname`.
* On NFS or SMB shares `fsGroup` may be ignored: set the rights on the share (uid/gid `10001` must be able to write).
* SMB (Azure Files) can refuse some ownership operations done by SQL Server; prefer NFS (Azure Files NFS, EFS, Filestore) when possible.
* Without a shared volume, SQL Server can write directly to the cloud (`BACKUP DATABASE ... TO URL`, `backupPath` being an
  `https://...` URL, with a credential created in SQL Server): this is a backup stored by SQL Server outside the Container of Blueberry, like mode 1.

The JDBC driver (`com.microsoft.sqlserver:mssql-jdbc`) must be in the class path.

# 3. Container

The container is where the backups are stored: Google Cloud Storage, S3, Azure, or a shared directory (`filesystem`). It must be reachable
from the cluster and from Blueberry. Blueberry uses it for two things:

* at the configuration step, to create the repository in the secondary storage (Elasticsearch);
* at the backup step, when the secondary storage is a database, to store the dump (see [2.3](#23-secondary-storage)).

The container is the one of the cluster (`container.containerType`: `gcs`, `s3`, `azure`, `filesystem`). The bucket, the region and the base
path are read in the cluster. The **credentials are not**: a cluster never publishes its secrets. Blueberry needs its own, with read/write
access to the bucket. Without them the container refuses the calls (for Google: *Anonymous caller does not have storage.objects.list access*).

The Validation page tests this with two verifications of the rule *Secondary storage* (only for a database):

* **SecSto.10**: the container contains the folder `storageDirectory`. **Configure** creates it.
* **SecSto.11**: Blueberry can write in this folder. It writes a small file `checkWrite`, then deletes it.

In an object store (S3, Azure, GCS) a folder is a prefix: creating one writes an empty marker object `.blueberry` in it.

## 3.1 Google Cloud Storage

Blueberry writes in the bucket with a Google **service account key** (a JSON file). Give the service account the role *Storage Object Admin* on
the bucket (the service account of the cluster can be used).

There are three ways to give the key, in `blueberry.orchestrationConfig.container.gcs`. The first one that is set wins:

| Parameter         | Environment variable                                          | Value                                             |
|-------------------|---------------------------------------------------------------|---------------------------------------------------|
| `credentials`     | `BLUEBERRY_ORCHESTRATIONCONFIG_CONTAINER_GCS_CREDENTIALS`     | the content of the JSON key, written in the YAML  |
| `credentialsFile` | `BLUEBERRY_ORCHESTRATIONCONFIG_CONTAINER_GCS_CREDENTIALSFILE` | the path of the JSON key file                     |
| none              | `GOOGLE_APPLICATION_CREDENTIALS`, or Workload Identity        | the default credentials of Google                 |

```yaml
blueberry:
  orchestrationConfig:
    container:
      containerType: gcs
      gcs:
        bucketName: my-bucket
        basePath: zeebecontainer
        credentialsFile: C:/keys/blueberry-gcs.json     # on a laptop
```

**In Kubernetes** the recommended way is to keep the key in a Secret, mount it as a file, and give the path in the variable. The key never
appears in the image, in the deployment YAML or in the logs.

1. Get the JSON: Google Cloud console > IAM > Service accounts > the account > Keys > Add key > JSON.
2. Store the file in a Secret:

   ```shell
   kubectl -n camunda create secret generic gcp-credentials-backup --from-file=key.json=my-key.json
   ```

3. Mount the Secret as a volume on `/var/secrets/gcp`, and set the variable to the path of the file. The name of the variable ends with
   `_CREDENTIALSFILE`: `_CREDENTIALS` is for the content of the JSON itself.

```yaml
spec:
  containers:
    - name: blueberry
      env:
        - name: BLUEBERRY_ORCHESTRATIONCONFIG_CONTAINER_GCS_CREDENTIALSFILE
          value: /var/secrets/gcp/key.json
      volumeMounts:
        - name: gcp-credentials-backup
          mountPath: /var/secrets/gcp
          readOnly: true
  volumes:
    - name: gcp-credentials-backup
      secret:
        secretName: gcp-credentials-backup
```

The Secret can be the one the cluster already uses for its own backup (same volume, same path as in the Helm values of Zeebe).

Alternatives:

* `credentials` with `valueFrom.secretKeyRef` on the same Secret: the JSON is given in the variable, with no volume. Simpler, but the content
  is in the environment of the process, visible to anyone who can `kubectl exec` in the pod.
* **GKE Workload Identity**: bind the Kubernetes service account of Blueberry to a Google service account that has access to the bucket, and
  set no parameter. Blueberry uses the default credentials: there is no key to create, store or rotate. This is the best option on GKE.

## 3.2 S3

Blueberry uses the default credential chain of AWS. The Blueberry YAML needs only the bucket and the region (read in the cluster).

* **EKS, recommended**: IAM role for service accounts (IRSA, or EKS Pod Identity). The service account of Blueberry gets a role with read/write
  access to the bucket. No key to store.
* **A key**: store `AWS_ACCESS_KEY_ID` and `AWS_SECRET_ACCESS_KEY` in a Secret and give them to the container with `valueFrom.secretKeyRef`.
  The role needs `s3:ListBucket`, `s3:GetObject`, `s3:PutObject` and `s3:DeleteObject`.
* On a laptop: `aws configure`, or the same two variables in the environment of the process.

## 3.3 Azure

The container name is read in the cluster (`container.azure.containerName`). Blueberry needs a **connection string** of the storage account,
read from the environment variable `ZEEBE_BROKER_DATA_BACKUP_AZURE_CONNECTIONSTRING` of the Blueberry process. Store it in a Secret and give it
with `valueFrom.secretKeyRef`.

## 3.4 Filesystem (Docker Compose)

A directory shared by Elasticsearch and Zeebe (a Docker volume) can be the container of the backups. It is the container of the
development environments.

```yaml
blueberry:
  zeebeActuatorUrl: http://localhost:9600
  elasticsearchurl: http://localhost:9200
  orchestrationConfig:
    container:
      containerType: filesystem
      filesystem:
        path: /usr/share/elasticsearch/backups/elasticsearch   # as Elasticsearch sees it
```

`path` is also the directory Blueberry uses to store its own files: Blueberry must see this directory at the same path as Elasticsearch (the
same volume, mounted at the same place).

**Elasticsearch repository.** **Configure** creates it, when it does not exist. Blueberry sends:

```shell
PUT /_snapshot/camunda
{"type": "fs", "settings": {"location": "/usr/share/elasticsearch/backups/elasticsearch"}}
```

This creates the **repository** where the snapshots will be written; a snapshot is created later by the backup. Elasticsearch accepts the
repository if:

* `path.repo` contains the directory (`path.repo=/usr/share/elasticsearch/backups` in the environment of the container);
* the directory exists and is writable by the user of Elasticsearch.

All the rules share one repository (`zeebeRecordRepository` and `optimizeRepository` have the same name): two repositories can't have the same
location.

**Zeebe.** The rule *Zeebe Container* reads the backup store of Zeebe in `/actuator/env`:

```
CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_STORE=FILESYSTEM
```

It checks that the store is the container type of Blueberry (`filesystem`). The directory of the Zeebe backup (`CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_FILESYSTEM_BASEPATH`) is internal to Zeebe: Blueberry does not read it. The environment of the
orchestration must let Blueberry read it:

```yaml
- MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE=health,prometheus,loggers,usage-metrics,env,configprops,exporters,partitions,cluster,backupRuntime,backupHistory,exporting
- MANAGEMENT_ENDPOINT_ENV_ACCESS=unrestricted
- MANAGEMENT_ENDPOINT_ENV_SHOWVALUES=ALWAYS
- MANAGEMENT_ENDPOINT_CONFIGPROPS_ACCESS=unrestricted
- MANAGEMENT_ENDPOINT_CONFIGPROPS_SHOWVALUES=ALWAYS
```

For development only: the values of the environment (passwords too) are visible on the management port. The rule also reads the older
variables (`ZEEBE_BROKER_DATA_BACKUP_*`) and the properties of the configuration file (`camunda.data.primary-storage.backup.*`).

# 4. Blueberry user interface

## 4.1 Dashboard page

The dashboard shows the backup status of the cluster.

The **Backup timeline** chart lists the **20** most recent backup IDs of the merged backup list, newest first. The color of a bar is the
status: complete, partial, in progress, failed or unknown.

The backup card shows:

* the total number of backups;
* complete backups (every active component reports the ID);
* partial backups (one or more active components do not report the ID);
* failed backups;
* **Latest backup**: the highest backup ID, its status and its time, when available;
* **In progress**: a warning banner and the current step, while a backup job is running.

The **Cluster parameters** card shows the topology (size, partitions, replication factor) and the status of the **Zeebe exporters**
(enabled or disabled). This is not the *pause* of the exporting during a backup: the pause is handled inside the backup job.

The **Scheduler** card stays inactive until the scheduler feature is implemented (v2).

Use **Refresh** to reload the data. The page reloads the dashboard every **2 minutes** and the connections every **60 seconds**.

If the timeline is empty, either no backup exists yet, or Blueberry can't reach Zeebe or its actuator (see the Connection card).

![Blueberry_Dashboard.png](images/Blueberry_Dashboard.png)

## 4.2 Backup page

The Backup page lists all the existing backups and starts a new one.

To start a backup, click **Start backup**. Blueberry calculates the next available backup ID and starts the process. The button is disabled
while a backup is in progress.

> The same operation can be called by a URL, to start a backup on a schedule (a cron job).

To use a specific ID, enter it and start the backup manually.

**Tag.** A backup can be started with a tag (for example `before-migration`). Zeebe has no name or tag for a backup, so Blueberry keeps the tags
in a cluster variable named `blueberry`: they are saved with the cluster and need no other storage. The list shows the tag of each backup and
can be filtered by tag.

### Backup completeness

Blueberry marks a backup **complete** when both conditions are true:

* the merged status is `COMPLETED`;
* every active component reports the backup ID.

Blueberry marks a backup **partial** when the merged status is `COMPLETED` and one or more active components do not report the ID.

The Backup page shows, for each ID, the components present and the components missing.

Optimize is optional: if `blueberry.optimizeActuatorUrl` is empty, Blueberry does not require Optimize.

A partial backup cannot be restored: the **Restore** button stays disabled.

![Blueberry_Backup.png](images/Blueberry_Backup.png)

## 4.3 Restore page

The Restore page lists the backups from the same API as the Backup page. Each row shows the backup ID, the time, the status and the components.

1. Click **Restore** on a complete backup.
2. Read the result of the preflight check in the confirmation dialog.
3. Click **Start restore**. It is possible only when live restore is enabled (`blueberry.restore.execution: true`, `false` by default).

For Camunda **8.10**, the restore uses the **Restore API**: everything goes through the REST API of the cluster. No Kubernetes is needed and
the brokers are not restarted
([Elasticsearch](https://docs.camunda.io/docs/next/self-managed/operational-guides/backup-restore/elasticsearch/es-restore-api/),
[RDBMS](https://docs.camunda.io/docs/next/self-managed/operational-guides/backup-restore/rdbms/rdbms-restore-api/)).
**The cluster is out of service during the restore.**

1. **Validate**, before any change: the REST API answers; the Zeebe backup (`GET /v2/backups/runtime/{id}`) is `COMPLETED`; the secondary
   storage has the backup (Elasticsearch: the snapshots `camunda_webapps_{id}_..._part_k_of_n` and `camunda_zeebe_records_backup_{id}`, and the
   index templates; a database: the backup file, or the backup of the history). With Elasticsearch, **Optimize must be stopped**: the REST API
   can't stop it, and Blueberry refuses to start while Optimize answers.
2. **Recovery mode**: `PATCH /v2/mode?mode=RECOVERING`. Blueberry waits until the partitions are in recovery mode.
3. **Restore the secondary storage**. The cluster stays in recovery mode.
   * Elasticsearch: a dry run of the restore of Zeebe (`POST /v2/restore?dryRun=true`), so nothing is deleted if Zeebe would refuse it. Then the
     indices are deleted (camunda, operate, tasklist, optimize, zeebe) and the snapshots are restored one by one.
   * A database (PostgreSQL, SQL Server): the restore with the native tool of the database, because Camunda has no API for it. The file is first
     copied from the container.
4. **Restore Zeebe**: `POST /v2/restore {"backupIds": [id]}` (for a database, after a dry run: Zeebe reads the exporter position in the
   restored database), then `GET /v2/restore` until it is finished.
5. The cluster leaves the recovery mode by itself. Blueberry checks `GET /v2/topology`.

If the restore fails before something is deleted, the cluster is put back in `PROCESSING` mode. After that point it stays in recovery mode:
fix the cause and start the restore again. **Never start a partially restored cluster.** After the restore, check the data in Operate and
Tasklist, and start Optimize.

The restore reads the snapshots in the **same repositories as the backup**: the repository of the history backup
(`orchestrationConfig.secondaryStorage.elasticsearch.backup.repositoryName`), `secondarystorage.elasticsearch.zeebeRecordRepository` and
`optimize.optimizeRepository`. There is no separate restore repository.
`GET /blueberry/api/configuration/repositories` returns, for each component, the repository of the configuration and the repository read in
the cluster (`/actuator/env` of the component). An empty `cluster` means that the component does not expose `env`. The same table is displayed in
the Backup, Restore and Parameters pages.

**Camunda version.** Blueberry restores with the Restore API of Camunda 8.10. If a step fails after the cluster was put in recovery mode, the
cluster stays in recovery mode (see above): Blueberry never starts a partially restored cluster. If the restore fails before any change
(steps 1 to 3), nothing was changed.

**API**

| Method | Path                                         | Purpose                                                        |
|--------|----------------------------------------------|----------------------------------------------------------------|
| GET    | `/blueberry/api/restore/readiness`           | Kubernetes + Elasticsearch connectivity and workload presence  |
| GET    | `/blueberry/api/restore/phases`              | Phase list for the active Camunda version                      |
| GET    | `/blueberry/api/restore/preflight?backupId=` | Completeness gate before restore                               |
| POST   | `/blueberry/api/restore/start`               | Start the restore plan (`{"backupId": n}`)                     |
| GET    | `/blueberry/api/restore/monitor`             | Progress and operation log                                     |

The **Restore** button stays disabled when the backup is partial or incomplete.

**Parameters of the restore.** The Restore API needs no Kubernetes: Blueberry calls the REST API of the cluster and the secondary storage.

| Parameter                                        | Default                 | Purpose                                                                                     |
|--------------------------------------------------|-------------------------|---------------------------------------------------------------------------------------------|
| `camunda.client.zeebe.restAddress`               | `http://localhost:8080` | REST API of the cluster (`/v2/mode`, `/v2/restore`). Or `blueberry.zeebeRestUrl`.           |
| `camunda.client.auth.username`, `password`       | empty                   | Basic authentication of the REST API (or `blueberry.zeebeRestUsername` and `zeebeRestPassword`). The user needs the permissions BACKUP and RESTORE. |
| `blueberry.orchestrationConfig.secondaryStorage` | detected                | `elasticsearch`, `postgres` or `sqlserver`, when the cluster does not give it               |
| `blueberry.restore.execution`                    | `false`                 | Live restore stays off until this is `true`                                                 |
| `blueberry.restore.zeebeRestoreTimeoutSeconds`   |                         | Time allowed for the restore of Zeebe                                                       |
| `blueberry.elasticsearchurl`                     | `http://localhost:9200` | Elasticsearch used to restore the snapshots                                                 |

Before starting a restore, call `GET /blueberry/api/restore/readiness`: the REST API answers, the secondary storage is known, and Optimize
is stopped (Elasticsearch).

## 4.4 Purge page

The Purge page deletes old backups. **This is destructive.**

1. **Set the selection.** The filters select backups in the list: by backup ID (one backup, or all up to it), by **Date from** (all the backups up to this date and time, included; 24-hour time), by **Date from (text)** (the same, typed as
   `2026-12-04 15:05`, in your time zone; the REST parameter is `backupDateFromSt`), by tag (no filter, no tag, or a specific tag; the tags
   offered are the ones found in the list), and by completeness (no filter, partial, complete). **All the criteria given must match (AND).** The check box **Keep partial backup consistent** (checked by default; REST parameter
   `keepPartialConsistent`) then adds to the selection the PARTIAL backups that follow its last (newest) backup, up to the first backup that is not
   partial: a partial backup cannot be restored without the backups before it.
   `GET /api/purge/scope` also checks what the purge leaves, and answers a `message` `{level, content}`: **ERROR** when a complete backup is deleted while the partial backups after it are kept, or a partial backup is
   deleted while a later partial backup of the same sequence is kept (Zeebe restores from the previous complete backup and applies the
   partial ones one by one, so the restore would break), **WARNING** when no complete backup is left. The check covers the criteria sent to
   Blueberry (ID and dates), not the tag and completeness filters nor manual changes in the list.
2. Click **Purge**: a confirmation dialog lists the backups.
3. After the confirmation, Blueberry calls `POST /api/purge/delete` with the list of the backup IDs. For each backup it asks, one after the
   other, Zeebe, the secondary storage (for a database, the file in the container) and Optimize to delete it.

The answer gives, for each backup, a status `REMOVED` or `ERROR` with a message. A component which has no data for the backup is **not** an
error: asking to delete a backup that the secondary storage never had gives `REMOVED`. A component that fails does not stop the others: the
backup is then `ERROR`, with the message of each failed component. In the list, a removed backup gets a gray **removed** tag and loses its
checkbox; a backup in error gets an **Error** tag and its message.

The tag of a removed backup is removed too.

## 4.5 Scheduler page

In development.

## 4.6 Validation page

The Validation page checks that the configuration is correct, component by component: are all the parameters set? Does every repository exist
in Elasticsearch? Is the container reachable, and can Blueberry write in it?

When something is missing, the page detects it and says so. The **Configure** button creates what Blueberry can create, for example the
repositories in Elasticsearch, or the folder of the container, when it knows all the information needed. See [the configuration](#5-configuration).

![Blueberry_Configuration.png](images/Blueberry_Configuration.png)

## 4.7 Parameters page

The page shows the parameters Blueberry uses. Check that all the values you expect are available.

![Blueberry_Parameters.png](images/Blueberry_Parameters.png)

The configuration is in `application.yaml`. With Spring Boot, any value can be overridden by an environment variable (see
[5.4](#54-parameters)).

# 5. Configuration

## 5.1 The repository names

To check the configuration or to create the repositories in Elasticsearch, Blueberry needs the repository names used by the cluster:

| Repository                      | In the cluster (environment variable)                                       | In Blueberry                                                                                | Default                        |
|---------------------------------|-----------------------------------------------------------------------------|---------------------------------------------------------------------------------------------|--------------------------------|
| History backup (secondary storage) | `CAMUNDA_DATA_SECONDARYSTORAGE_ELASTICSEARCH_BACKUP_REPOSITORYNAME`       | `orchestrationConfig.secondaryStorage.elasticsearch.backup.repositoryName`                  | `camunda_zeebe_records_backup` |
| Zeebe records                   |                                                                             | `secondarystorage.elasticsearch.zeebeRecordRepository`                                      | `camunda_zeebe_records_backup` |
| Optimize                        | `CAMUNDA_OPTIMIZE_BACKUP_REPOSITORY_NAME`                                   | `optimize.optimizeRepository`                                                               | `camunda`                      |

> ATTENTION: the values in Blueberry must match **exactly** the names used by the cluster.

Example, in the `orchestration` environment of the Helm values (Zeebe, Operate and Tasklist are one application since 8.8):

```yaml
orchestration:
  env:
    - name: CAMUNDA_DATA_SECONDARYSTORAGE_ELASTICSEARCH_BACKUP_REPOSITORYNAME
      value: "camunda_zeebe_records_backup"
    - name: CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_STORE
      value: "GCS"
    - name: CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_GCS_BUCKETNAME
      value: "my-bucket"
    - name: CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_GCS_BASEPATH
      value: "zeebecontainer"
```

> Blueberry tries the actuator first (see below). If the actuator is not accessible, it uses the values of its configuration
> (`blueberry.orchestrationConfig` and the keys of the table above). On Kubernetes they can be overridden with environment variables.

## 5.2 The actuator environment

Blueberry calls `/actuator/env` on the application. If the call fails, it uses the information defined in its configuration.

The actuator is not open by default. Its environment may contain passwords, so **it is not recommended to open it permanently**. It can be
opened only for the configuration, when you need to click **Check** or **Configure**: once in the life of the system.

To open it, set `management.endpoints.web.exposure.include` and set `management.endpoint.env.show.values` to `ALWAYS`:

```yaml
orchestration:
  env:
    - name: management.endpoints.web.exposure.include
      value: health, prometheus, loggers, usage-metrics, backups, env
    - name: management.endpoint.env.show.values
      value: ALWAYS
optimize:
  env:
    - name: MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE
      value: health,configprops,backups,env
    - name: MANAGEMENT_ENDPOINT_ENV_SHOWVALUES
      value: ALWAYS
```

> ATTENTION: opening the actuator is a security risk. Open it only for the configuration step. When the configuration is done (Blueberry has
> created the repositories in Elasticsearch), remove these entries.

The default value of `management.endpoints.web.exposure.include` already contains some entries, so redefining it means adding all the
default values. They are listed in the documentation of the monitoring of Camunda:
https://docs.camunda.io/docs/self-managed/operational-guides/monitoring/

## 5.3 Connect a local Blueberry to a cluster

Blueberry needs to reach several ports of the cluster. A Blueberry running on your PC reaches the cluster in one of two ways:

* **Port-forward** (`kubectl port-forward`): one port of your PC is connected to one pod or service port.
* **Proxy** (`kubectl proxy`): one port of your PC (8001) gives access, through the Kubernetes API, to any service or pod of the cluster.

Both need Kubernetes access from your PC: `gcloud auth login`, then `gcloud container clusters get-credentials ...` (and the plugin
`gke-gcloud-auth-plugin` on GKE). Replace `camunda` by your namespace, and `camunda-...` by the names of your Helm release.

### What Blueberry must reach

| Element                         | Port  | Used for                                                                                 | Blueberry parameter                                           |
|---------------------------------|-------|------------------------------------------------------------------------------------------|---------------------------------------------------------------|
| Zeebe gateway, REST API         | 8080  | The backup: pause/resume the exporting, runtime backup (`/v2/exporting`, `/v2/backups`). | `camunda.client.zeebe.restAddress`                            |
| Zeebe gateway, gRPC             | 26500 | The Zeebe client: topology, version, cluster information.                                | `camunda.client.zeebe.grpcAddress`                            |
| Zeebe, actuator (management)    | 9600  | Connection check, exporters, partitions, the configuration (`/actuator/env`).            | `blueberry.zeebeActuatorUrl`, `blueberry.zeebeActuatorPodUrl` |
| Elasticsearch                   | 9200  | The snapshots of the secondary storage: list, repositories, restore.                     | `blueberry.elasticsearchurl`                                  |
| Optimize, actuator (management) | 8092  | The Optimize backup.                                                                     | `blueberry.optimizeActuatorUrl`                               |

Since Camunda 8.8, Operate and Tasklist are part of the orchestration cluster (the Zeebe pods): they have no port of their own. The Zeebe
gateway service gives the three ports 8080, 9600 and 26500.

### Port-forward

```shell
# Zeebe: REST API (backup), gRPC (client), actuator (management)
kubectl port-forward svc/camunda-zeebe-gateway 8080:8080   -n camunda &
kubectl port-forward svc/camunda-zeebe-gateway 26500:26500 -n camunda &
kubectl port-forward svc/camunda-zeebe-gateway 9600:9600   -n camunda &

# One actuator per broker, if blueberry.zeebeActuatorPodUrl uses the broker number (see below)
kubectl port-forward pod/camunda-zeebe-0 9600:9600 -n camunda &
kubectl port-forward pod/camunda-zeebe-1 9601:9600 -n camunda &
kubectl port-forward pod/camunda-zeebe-2 9602:9600 -n camunda &

# Elasticsearch (the secondary storage)
kubectl port-forward svc/elasticsearch-master 9200:9200 -n camunda &

# Optimize (if Optimize is deployed)
kubectl port-forward svc/camunda-optimize 8092:8092 -n camunda &
```

The matching configuration:

```yaml
blueberry:
  zeebeActuatorUrl: http://localhost:9600
  # The url contains {BROKERID}: http://localhost:960{BROKERID} gives 9600, 9601, 9602
  zeebeActuatorPodUrl: http://localhost:960{BROKERID}
  elasticsearchurl: http://localhost:9200
  optimizeActuatorUrl: http://localhost:8092
camunda:
  client:
    zeebe:
      restAddress: http://localhost:8080
      grpcAddress: http://localhost:26500
```

To see the applications, open `http://localhost:8080/operate` and `http://localhost:8080/tasklist`.

### Why a proxy: the pods restart

A `kubectl port-forward` is connected to **one pod**: even when it is started on a service, kubectl chooses a pod when it starts. When this pod
is deleted or restarted, the port-forward breaks (`lost connection to pod`) and does not reconnect.

With the Restore API (Camunda 8.10) the restore does **not** restart the brokers: the cluster goes into recovery mode and comes back, and a
port-forward survives. The proxy is still the safer choice: a pod restart for any other reason (an upgrade, a node failure, the restore of
Camunda 8.8 or 8.9 by the Restore Application, which stops all the components) breaks every port-forward.

The proxy does not have this problem. `kubectl proxy` goes through the Kubernetes API, which looks for the service or the pod **at each
request**: after a restart, the next request reaches the new pod. One port gives access to the actuator, the REST API and every pod.

```shell
kubectl proxy --port=8001
```

The URL of a service or of a pod through the proxy:

```
http://localhost:8001/api/v1/namespaces/{namespace}/services/{service}:{port}/proxy/{path}
http://localhost:8001/api/v1/namespaces/{namespace}/pods/{pod}:{port}/proxy/{path}
```

The configuration with the proxy:

```yaml
blueberry:
  # Actuator of the Zeebe gateway, and of each broker (the pod name camunda-zeebe-0 is stable: it is a StatefulSet)
  zeebeActuatorUrl: http://localhost:8001/api/v1/namespaces/camunda/services/camunda-zeebe-gateway:9600/proxy
  zeebeActuatorPodUrl: http://localhost:8001/api/v1/namespaces/camunda/pods/camunda-zeebe-{BROKERID}:9600/proxy
  optimizeActuatorUrl: http://localhost:8001/api/v1/namespaces/camunda/services/camunda-optimize:8092/proxy
  # Elasticsearch is not stopped by the restore: a port-forward is enough
  elasticsearchurl: http://localhost:9200
camunda:
  client:
    zeebe:
      # The proxy is HTTP: the Zeebe client uses the REST API. The gRPC port (26500) can't go through the proxy.
      preferRestOverGrpc: true
      restAddress: http://localhost:8001/api/v1/namespaces/camunda/services/camunda-zeebe-gateway:8080/proxy
      grpcAddress: http://localhost:26500
```

Remarks:

* The proxy is HTTP only. The gRPC port 26500 can't go through it, which is why the REST address is used (`preferRestOverGrpc: true`).
  The backup (pause, runtime backup) uses the REST API only, so it works with the proxy.
* The proxy uses your Kubernetes credentials (the `gcloud` login); Blueberry gives no credentials to the proxy. A request to the actuator
  through the proxy is a request to the Kubernetes API: your account needs the right to read the services and pods.
* The restore does not stop Elasticsearch (it stops all the other components). A simple port-forward on `elasticsearch-master` works, and the
  proxy works too: `.../services/elasticsearch-master:9200/proxy`.
* Keep `kubectl proxy` open in one terminal, and the port-forward you need (Elasticsearch) in another.

### Check the access

```shell
# Through a port-forward: 401 or 200 means that the REST API answers (it asks for a login)
curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8080/v2/topology

# Through the proxy
curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8001/api/v1/namespaces/camunda/services/camunda-zeebe-gateway:9600/proxy/actuator/health
```

* `Unable to listen on port ...: address already in use`: another port-forward, or another program, already uses this port on your PC.
* From Windows, with `kubectl` running in WSL: Windows may not reach the ports of WSL. Start the commands in the same system as Blueberry.

## 5.4 Parameters

The configuration is in `application.yaml`. With Spring Boot, any value can be overridden with an environment variable (for example
`blueberry.zeebeActuatorUrl` becomes `BLUEBERRY_ZEEBEACTUATORURL`). The Parameters page shows the values Blueberry uses.

**Connections and general parameters**

| Parameter                                         | Description                                                                                        | Default value                       |
|---------------------------------------------------|----------------------------------------------------------------------------------------------------|-------------------------------------|
| `server.port`                                     | Port of Blueberry                                                                                  | 9082                                |
| `blueberry.zeebeActuatorUrl`                      | URL of the actuator of Zeebe                                                                       | http://localhost:9600               |
| `blueberry.elasticsearchurl`                      | URL of Elasticsearch                                                                               | http://localhost:9200               |
| `blueberry.optimizeActuatorUrl`                   | URL of the actuator of Optimize                                                                    | http://camunda-optimize:9600        |
| `camunda.client.mode`                             | Mode of the Camunda client                                                                         | self-managed                        |
| `camunda.client.auth.method`, `username`, `password` | Authentication of the REST API of the cluster. The user needs the permissions BACKUP and RESTORE | basic, demo, demo                   |
| `camunda.client.zeebe.restAddress`                | REST API of the cluster. Or `blueberry.optimize.zeebeRestUrl`                                      | http://localhost:8080               |
| `blueberry.restore.execution`                     | Live restore stays off until this is `true`                                                       | false                               |

**Backup of the secondary storage** (`blueberry.secondarystorage`)

| Parameter                                                | Description                                                                                         | Default value                    |
|----------------------------------------------------------|-----------------------------------------------------------------------------------------------------|----------------------------------|
| `backup`                                                 | Blueberry runs the backup of the secondary storage. If false, CONTINUOUS must be set in the engine  | true                             |
| `postgres.host`, `port`                                  | Where the database is, from the machine of Blueberry                                                | localhost, 5432                  |
| `postgres.database`, `username`, `password`              | The database `pg_dump` saves and its user (required). The password is optional                     | empty                            |
| `postgres.localDirectory`                                | Directory of the machine of Blueberry where `pg_dump` writes and `pg_restore` reads (required)     | empty                            |
| `postgres.storageDirectoryInContainer`                            | Folder of the container where the dump files are kept                                               | postgres                         |
| `postgres.moveInContainer`                               | true: the dump is moved into the container. false: it stays in `localDirectory`                      | true                             |
| `postgres.pgDump`, `pgRestore`                           | Path of the tools, if they are not in the PATH                                                      | pg_dump, pg_restore              |
| `sqlserver.url`, `username`, `password`, `database`     | How Blueberry reaches SQL Server (JDBC). Empty: not used                                            | empty                            |
| `sqlserver.backupPath`                                   | Where SQL Server writes the backup (a path on the server, or a URL)                                 | empty (required)                 |
| `sqlserver.localDirectory`                               | Directory of the machine of Blueberry where `backupPath` is visible. Set: the file is moved to the container | empty                     |
| `sqlserver.storageDirectory`                             | Folder of the container for the SQL Server backups (used with `localDirectory`)                    | sqlserver                        |
| `sqlserver.moveInContainer`                              | false: the file stays in `backupPath` even if `localDirectory` is set                              | true                             |
| `elasticsearch.enabled`                                  | Back up Elasticsearch, and let Configure create its repositories                                    | true                             |
| `elasticsearch.zeebeRecordRepository`                    | The Zeebe records need a backup: the name of the repository to create                              | camunda_zeebe_records_backup     |
| `elasticsearch.zeebeRecordContainerBasePath`             | In the container, the folder of the repository of the Zeebe records                                 | /zeeberecord                     |
| `elasticsearch.zeebeRecordBasePath`                      | In the container, the folder to save the backup information of the Zeebe records                    | zeeberecordbackup                |

**Optimize** (`blueberry.optimize`)

| Parameter              | Description                                                                          | Default value |
|------------------------|--------------------------------------------------------------------------------------|---------------|
| `enabled`              | Optimize is in the cluster                                                           | false         |
| `optimizeRepository`   | The Elasticsearch repository of the Optimize backup (same name as the cluster)       | camunda       |
| `containerBasePath`    | In the container, the folder of the Optimize repository                              | /optimize     |
| `optimizeIndexPrefix`  | Prefix of the indices of Optimize                                                    | empty         |
| `zeebeRestUrl`         | REST API used by the backup. Default: the rest address of the Camunda client         |               |

**Where Optimize runs** (`blueberry.cluster`). The restore stops Optimize (the REST API can't) and starts it again.

| Parameter                                      | Description                                                                                  | Default value |
|------------------------------------------------|----------------------------------------------------------------------------------------------|---------------|
| `type`                                         | `kubernetes` or `docker`                                                                     | kubernetes    |
| `kubernetes.namespace`                         | Namespace of the cluster                                                                     | camunda       |
| `kubernetes.helmRelease`                       | Helm release: the Deployment of Optimize is `optimizeDeployment`, else `<helmRelease>-optimize` | camunda       |
| `kubernetes.kubeConfig`, `kubeContext`         | A kubeconfig file, or a context of `~/.kube/config`. Inside the cluster: give a service account to the pod | empty |
| `kubernetes.podDeleteTimeoutSeconds`           | Time allowed for the pods to stop                                                            | 300           |
| `docker.command`, `host`                       | The docker executable (in the PATH of Blueberry), and optionally `--host`                    | docker        |
| `docker.optimizeContainerFilter`               | Every container whose name contains this text is Optimize                                    | optimize      |
| `docker.stopTimeoutSeconds`                    | Time allowed for the container to stop                                                       | 60            |

**Configuration of the orchestration cluster** (`blueberry.orchestrationConfig`). Blueberry reads these values in `/actuator/env` of Zeebe
first, and uses them when the actuator can't be reached or does not give the variable.

| Parameter                                              | Cluster variable                                                      | Description                                                                          | Default value                    |
|--------------------------------------------------------|-----------------------------------------------------------------------|--------------------------------------------------------------------------------------|----------------------------------|
| `secondaryStorage.type`                                | `CAMUNDA_DATA_SECONDARYSTORAGE_TYPE`                                  | `elasticsearch`, `postgres` or `sqlserver` (with `rdbms`, the vendor is read in the JDBC url) | elasticsearch                |
| `secondaryStorage.rdbms.url`                           | `CAMUNDA_DATA_SECONDARYSTORAGE_RDBMS_URL`                             | JDBC url of the cluster                                                              |                                  |
| `secondaryStorage.elasticsearch.urls`                  | `CAMUNDA_DATA_SECONDARYSTORAGE_ELASTICSEARCH_URLS`                    | The nodes, separated by commas. Empty: one Elasticsearch (`blueberry.elasticsearchurl`). When set, the repository is checked on each node | empty |
| `secondaryStorage.elasticsearch.backup.repositoryName` | `CAMUNDA_DATA_SECONDARYSTORAGE_ELASTICSEARCH_BACKUP_REPOSITORYNAME`   | Repository of the history backup                                                     | camunda_zeebe_records_backup     |
| `secondaryStorage.elasticsearch.indexPrefix`           | `CAMUNDA_DATA_SECONDARYSTORAGE_ELASTICSEARCH_INDEXPREFIX`             | Prefix of the indices of the secondary storage                                       | empty                            |
| `zeebeRecordIndexPrefix`                               | `ZEEBE_BROKER_EXPORTERS_ELASTICSEARCH_ARGS_INDEX_PREFIX`              | Prefix of the indices of the Zeebe records, which Optimize reads                     | empty                            |
| `optimize.optimizeIndexPrefix`                         | `CAMUNDA_OPTIMIZE_ELASTICSEARCH_SETTINGS_INDEX_PREFIX`                | Prefix of the indices of Optimize                                                    | empty                            |
| `container.containerType`                              | `CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_STORE`                            | `gcs`, `s3`, `azure` or `filesystem`                                               | gcs                              |
| `container.azure.containerName`                        | `CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_AZURE_CONTAINERNAME`              | If azure, the name of the container                                                  | "YourAzureContainerName"         |
| `container.s3.bucketName`, `region`                    | `CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_S3_BUCKETNAME`, `_S3_REGION`      | If S3, the bucket and its region                                                     | "YourS3Bucket", "us-east-2"      |
| `container.gcs.bucketName`, `basePath`                 | `CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_GCS_BUCKETNAME`, `_GCS_BASEPATH`  | If gcs, the bucket and the base path                                                 | (an example bucket), zeebecontainer |
| `container.gcs.credentials`                            |                                                                       | Content of the Google service account key (JSON). Wins over `credentialsFile`. See [3.1](#31-google-cloud-storage) | empty |
| `container.gcs.credentialsFile`                        |                                                                       | Path of the Google service account key file. Else the default credentials of Google  | empty                            |
| `container.filesystem.path`                            |                                                                       | If filesystem, the directory of the Elasticsearch repository, as Elasticsearch sees it (`path.repo` must contain it) | not set  |
| `backupContinuous`                                     | `CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_CONTINUOUS`                       | Continuous backups                                                                   | true                             |
| `backupSchedule`                                       | `CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_SCHEDULE`                         | Schedule of the continuous backups                                                   | PT10M                            |
| `backupCheckpointInterval`                             | `CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_CHECKPOINTINTERVAL`               | Interval of the checkpoints                                                          | PT1M                             |
| `backupRetentionWindow`                                | `CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_RETENTION_WINDOW`                 | How long the backups are kept                                                        | P7D                              |

## 5.5 Development

See [Development.md](../dev/Development.md).
