package io.camunda.blueberry.platform.componentconfig;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The parameters of the orchestration cluster (Zeebe, Operate, Tasklist): for each of them, how to find it in the actuator
 * (/actuator/env of the cluster) and in the configuration of Blueberry (blueberry.orchestrationConfig).
 * The values are read by {@link ParameterValue}. The parameters of Optimize are in {@link OptimizeParameter}.
 */
public final class OrchestrationParameter {
    private OrchestrationParameter() {
    }

    /**
     * The keys of the normalized result of accessParameters() (ResultParameter): they are not parameters of the cluster
     */
    public static final String CONTAINER_BUCKETNAME = "container.bucketName";
    public static final String CONTAINER_BASEPATH = "container.basePath";
    public static final String AZURE_CONNECTIONSTRING = "ZEEBE_BROKER_DATA_BACKUP_AZURE_CONNECTIONSTRING";
    public static final String STORE_GCS = "GCS";
    public static final String STORE_S3 = "S3";
    public static final String STORE_AZURE = "AZURE";
    public static final String STORE_FILESYSTEM = "FILESYSTEM";
    /**
     * Where the fallback values are in the application.yaml: blueberry.orchestrationConfig.{blueberryConfig of the parameter}.
     * The container of the backups (type, filesystem, gcs, s3, azure) is under blueberry.orchestrationConfig.container
     */
    public static final String CONFIG_PREFIX = "blueberry.orchestrationConfig.";
    /**
     * The directory of the Elasticsearch repository (type fs), as Elasticsearch sees it. Only in the configuration:
     * it is not a variable of Zeebe
     */
    public static final ParameterDefinition FILESYSTEM_PATH = new ParameterDefinition(List.of(), "container.filesystem.path");
    /**
     * The secondary storage of the cluster: elasticsearch, opensearch, rdbms... In the actuator camunda.data.secondary-storage.type,
     * in the YAML of Blueberry secondaryStorage
     */
    public static final ParameterDefinition SECONDARY_STORAGE = new ParameterDefinition(
            List.of("camunda.data.secondary-storage.type", "camunda.data.secondaryStorage.type", "CAMUNDA_DATA_SECONDARYSTORAGE_TYPE"), "secondaryStorage.type");
    /**
     * The JDBC url of the secondary storage when its type is rdbms: it gives the vendor
     */
    public static final ParameterDefinition SECONDARY_STORAGE_RDBMS_URL = new ParameterDefinition(
            List.of("camunda.data.secondary-storage.rdbms.url", "camunda.data.secondaryStorage.rdbms.url", "CAMUNDA_DATA_SECONDARYSTORAGE_RDBMS_URL"), "secondaryStorage.rdbms.Url");
    /**
     * The Elasticsearch snapshot repository of the history backup (POST /v2/backups/history). The cluster has no default value:
     * without it the history backup is refused (403 "No backup repository configured")
     */
    public static final ParameterDefinition BACKUP_REPOSITORY_NAME = new ParameterDefinition(
            List.of("camunda.data.secondary-storage.elasticsearch.backup.repository-name", "CAMUNDA_DATA_SECONDARYSTORAGE_ELASTICSEARCH_BACKUP_REPOSITORYNAME",
                    "camunda.data.secondary-storage.opensearch.backup.repository-name", "CAMUNDA_DATA_SECONDARYSTORAGE_OPENSEARCH_BACKUP_REPOSITORYNAME"), "secondaryStorage.elasticsearch.backup.repositoryName");
    /**
     * For each parameter (the name), the names searched in /actuator/env: the first one found wins
     */
    public static final Map<String, List<String>> ENVIRONMENT;
    public enum BackupMode {CONTINUOUS, MANUAL, UNKNOWN}
    /**
     * The variables of Zeebe 8.10 (primary storage) and the variables of the older versions (8.8), with the property of the
     * configuration file: Blueberry searches each of them in /actuator/env
     */
    static final String ENV_PREFIX = "CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_";
    static final String LEGACY_PREFIX = "ZEEBE_BROKER_DATA_BACKUP_";
    static final String PROPERTY_PREFIX = "camunda.data.primary-storage.backup.";
    public static final ParameterDefinition CONTAINER_CONTAINERTYPE = new ParameterDefinition(
            List.of(ENV_PREFIX + "STORE", LEGACY_PREFIX + "STORE", PROPERTY_PREFIX + "store"), "container.containerType");
    public static final List<String> PARAMETERS_KEYS = List.of(CONTAINER_CONTAINERTYPE.name(), "backupStore", "container.azure.connectionString");
    public static final ParameterDefinition FILESYSTEM_BASEPATH = new ParameterDefinition(
            List.of(ENV_PREFIX + "FILESYSTEM_BASEPATH", LEGACY_PREFIX + "FILESYSTEM_BASEPATH", PROPERTY_PREFIX + "filesystem.base-path"), "container.filesystem.basePath");
    public static final ParameterDefinition GCS_BUCKETNAME = new ParameterDefinition(
            List.of(ENV_PREFIX + "GCS_BUCKETNAME", LEGACY_PREFIX + "GCS_BUCKETNAME", PROPERTY_PREFIX + "gcs.bucket-name"), "container.gcs.bucketName");
    public static final ParameterDefinition GCS_BASEPATH = new ParameterDefinition(
            List.of(ENV_PREFIX + "GCS_BASEPATH", LEGACY_PREFIX + "GCS_BASEPATH", PROPERTY_PREFIX + "gcs.base-path"), "container.gcs.basePath");
    public static final ParameterDefinition S3_BUCKETNAME = new ParameterDefinition(
            List.of(ENV_PREFIX + "S3_BUCKETNAME", LEGACY_PREFIX + "S3_BUCKETNAME", PROPERTY_PREFIX + "s3.bucket-name"), "container.s3.bucketName");
    public static final ParameterDefinition S3_BASEPATH = new ParameterDefinition(
            List.of(ENV_PREFIX + "S3_BASEPATH", LEGACY_PREFIX + "S3_BASEPATH", PROPERTY_PREFIX + "s3.base-path"), "container.s3.basePath");
    public static final ParameterDefinition S3_REGION = new ParameterDefinition(
            List.of(ENV_PREFIX + "S3_REGION", LEGACY_PREFIX + "S3_REGION", PROPERTY_PREFIX + "s3.region"), "container.s3.region");
    public static final ParameterDefinition AZURE_CONTAINERNAME = new ParameterDefinition(
            List.of(ENV_PREFIX + "AZURE_CONTAINERNAME", LEGACY_PREFIX + "AZURE_CONTAINERNAME", PROPERTY_PREFIX + "azure.container-name"), "container.azure.containerName");
    public static final ParameterDefinition AZURE_BASEPATH = new ParameterDefinition(
            List.of(ENV_PREFIX + "AZURE_BASEPATH", LEGACY_PREFIX + "AZURE_BASEPATH", PROPERTY_PREFIX + "azure.base-path"), "container.azure.basePath");
    // The backup schedule of the primary storage
    public static final ParameterDefinition BACKUP_CONTINUOUS = new ParameterDefinition(
            List.of(ENV_PREFIX + "CONTINUOUS", PROPERTY_PREFIX + "continuous"), "backupContinuous");
    public static final ParameterDefinition BACKUP_SCHEDULE = new ParameterDefinition(
            List.of(ENV_PREFIX + "SCHEDULE", PROPERTY_PREFIX + "schedule"), "backupSchedule");
    public static final ParameterDefinition BACKUP_CHECKPOINT_INTERVAL = new ParameterDefinition(
            List.of(ENV_PREFIX + "CHECKPOINTINTERVAL", PROPERTY_PREFIX + "checkpoint-interval"), "backupCheckpointInterval");
    public static final ParameterDefinition BACKUP_RETENTION_WINDOW = new ParameterDefinition(
            List.of(ENV_PREFIX + "RETENTION_WINDOW", PROPERTY_PREFIX + "retention.window"), "backupRetentionWindow");
    /**
     * All the parameters collected from the cluster
     */
    public static final List<ParameterDefinition> PARAMETERS = List.of(CONTAINER_CONTAINERTYPE, FILESYSTEM_BASEPATH, FILESYSTEM_PATH,
            GCS_BUCKETNAME, GCS_BASEPATH, S3_BUCKETNAME, S3_BASEPATH, S3_REGION, AZURE_CONTAINERNAME, AZURE_BASEPATH,
            SECONDARY_STORAGE, SECONDARY_STORAGE_RDBMS_URL, BACKUP_REPOSITORY_NAME,
            BACKUP_CONTINUOUS, BACKUP_SCHEDULE, BACKUP_CHECKPOINT_INTERVAL, BACKUP_RETENTION_WINDOW);

    static {
        Map<String, List<String>> environment = new LinkedHashMap<>();
        for (ParameterDefinition definition : PARAMETERS) {
            environment.put(definition.name(), definition.actuatorNames());
        }
        ENVIRONMENT = Collections.unmodifiableMap(environment);
    }

    /* ******************************************************************** */
    /*  What the parameters say about the secondary storage and the backup   */
    /* ******************************************************************** */

    /**
     * The backup mode of the cluster, from the parameter backupContinuous
     *
     * @return CONTINUOUS, MANUAL, or UNKNOWN if the cluster does not say
     */
    public static BackupMode getBackupContinuous(ParameterValue values) {
        String continuous = values.getParameterString(BACKUP_CONTINUOUS);
        return continuous.isEmpty() ? BackupMode.UNKNOWN : Boolean.parseBoolean(continuous) ? BackupMode.CONTINUOUS : BackupMode.MANUAL;
    }

    /**
     * @return the type of the secondary storage of the cluster (elasticsearch, opensearch, rdbms), empty if it is unknown
     */
    public static String getSecondaryStorage(ParameterValue values) {
        return values.getParameterString(SECONDARY_STORAGE);
    }

    /**
     * @return the JDBC url of the secondary storage when its type is rdbms, in lower case, empty if there is none
     */
    public static String getSecondaryStorageRdbmsUrl(ParameterValue values) {
        return values.getParameterString(SECONDARY_STORAGE_RDBMS_URL).toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * The name of the implementation of the secondary storage: the type (elasticsearch, opensearch), or for rdbms the vendor of the JDBC url
     * (postgres, sqlserver). This is the name the storages of Blueberry answer to.
     *
     * @return the name, empty if it is unknown
     */
    public static String getSecondaryStorageName(ParameterValue values) {
        String type = getSecondaryStorage(values);
        return "rdbms".equalsIgnoreCase(type) ? getSecondaryStorageKind(values) : type;
    }

    /**
     * The vendor of the database when the secondary storage is rdbms, read in the JDBC url of the cluster
     * (jdbc:postgresql: gives postgres, jdbc:sqlserver: gives sqlserver...).
     *
     * @return the vendor, empty if the type is not rdbms, or if the JDBC url is not readable
     */
    public static String getSecondaryStorageKind(ParameterValue values) {
        if (!"rdbms".equalsIgnoreCase(getSecondaryStorage(values))) {
            return ""; // unknown type
        }
        String url = getSecondaryStorageRdbmsUrl(values);
        if (url.startsWith("jdbc:postgresql:")) {
            return "postgres";
        }
        if (url.startsWith("jdbc:sqlserver:")) {
            return "sqlserver";
        }
        // mysql, mariadb, oracle, h2...: the vendor of the url, without an implementation in Blueberry
        return url.startsWith("jdbc:") ? url.substring(5, url.indexOf(':', 5) > 0 ? url.indexOf(':', 5) : url.length()) : "";
    }
}
