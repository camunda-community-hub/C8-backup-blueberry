package io.camunda.blueberry.platform.componentconfig;

import io.camunda.blueberry.config.BlueberryConfig;
import io.camunda.blueberry.connect.BackupConnectInt;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * The parameters of the orchestration cluster (Zeebe, Operate, Tasklist): for each of them, how to find it in the actuator
 * (/actuator/env of the cluster) and in the configuration of Blueberry (blueberry.orchestrationConfig).
 * The values are loaded by {@link ParameterFactory} (the cache of all the parameters), at the start of Blueberry and when a rule asks it.
 * The parameters of Optimize are in {@link OptimizeParameter}.
 */
@Component
public class OrchestrationParameter {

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
     * @return the key of the parameter in the configuration of Blueberry (blueberry.orchestrationConfig.container.containerType)
     */
    public static String configKey(ParameterDefinition definition) {
        return CONFIG_PREFIX + definition.blueberryConfig();
    }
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
            List.of("camunda.data.secondary-storage.rdbms.url", "camunda.data.secondaryStorage.rdbms.url", "CAMUNDA_DATA_SECONDARYSTORAGE_RDBMS_URL"), "secondaryStorage.rdbms.url");
    /**
     * The Elasticsearch snapshot repository of the history backup (POST /v2/backups/history). The cluster has no default value:
     * without it the history backup is refused (403 "No backup repository configured")
     */
    public static final ParameterDefinition BACKUP_REPOSITORY_NAME = new ParameterDefinition(
            List.of("camunda.data.secondary-storage.elasticsearch.backup.repository-name", "CAMUNDA_DATA_SECONDARYSTORAGE_ELASTICSEARCH_BACKUP_REPOSITORYNAME",
                    "camunda.data.secondary-storage.opensearch.backup.repository-name", "CAMUNDA_DATA_SECONDARYSTORAGE_OPENSEARCH_BACKUP_REPOSITORYNAME"), "secondaryStorage.elasticsearch.backup.repositoryName");
    /**
     * The Elasticsearch or OpenSearch nodes of the secondary storage (a list, separated by commas). When the list exists, the snapshot
     * repository must exist on each of them
     */
    public static final ParameterDefinition SECONDARY_STORAGE_URLS = new ParameterDefinition(
            List.of("CAMUNDA_DATA_SECONDARYSTORAGE_ELASTICSEARCH_URLS", "CAMUNDA_DATA_SECONDARYSTORAGE_OPENSEARCH_URLS",
                    "camunda.data.secondary-storage.elasticsearch.urls", "camunda.data.secondary-storage.opensearch.urls"), "secondaryStorage.elasticsearch.urls");
    /**
     * The prefix of the indices of the secondary storage (Elasticsearch or OpenSearch): the Camunda exporter (Operate, Tasklist...).
     * https://docs.camunda.io/docs/self-managed/deployment/helm/configure/database/elasticsearch/prefix-elasticsearch-indices/
     * Empty by default.
     */
    public static final ParameterDefinition SECONDARY_INDEX_PREFIX = new ParameterDefinition(
            List.of("CAMUNDA_DATA_SECONDARYSTORAGE_ELASTICSEARCH_INDEXPREFIX", "CAMUNDA_DATA_SECONDARYSTORAGE_OPENSEARCH_INDEXPREFIX",
                    "camunda.data.secondary-storage.elasticsearch.index-prefix", "camunda.data.secondary-storage.opensearch.index-prefix"),
            "secondaryStorage.elasticsearch.indexPrefix");
    /**
     * The prefix of the indices of the Zeebe records (the exporter of Zeebe, read by Optimize). Default: zeebe-record
     */
    public static final ParameterDefinition ZEEBE_RECORD_INDEX_PREFIX = new ParameterDefinition(
            List.of("ZEEBE_BROKER_EXPORTERS_ELASTICSEARCH_ARGS_INDEX_PREFIX", "ZEEBE_BROKER_EXPORTERS_OPENSEARCH_ARGS_INDEX_PREFIX",
                    "zeebe.broker.exporters.elasticsearch.args.index.prefix", "zeebe.broker.exporters.opensearch.args.index.prefix"),
            "zeebeRecordIndexPrefix");
    public static final String DEFAULT_ZEEBE_RECORD_INDEX_PREFIX = "zeebe-record";
    /**
     * For each parameter (the name), the names searched in /actuator/env: the first one found wins
     */
    public static final Map<String, List<String>> ENVIRONMENT;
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
    public static final List<ParameterDefinition> PARAMETERS = List.of(CONTAINER_CONTAINERTYPE, FILESYSTEM_PATH,
            GCS_BUCKETNAME, GCS_BASEPATH, S3_BUCKETNAME, S3_BASEPATH, S3_REGION, AZURE_CONTAINERNAME, AZURE_BASEPATH,
            SECONDARY_STORAGE, SECONDARY_STORAGE_RDBMS_URL, SECONDARY_STORAGE_URLS, BACKUP_REPOSITORY_NAME,
            BACKUP_CONTINUOUS, BACKUP_SCHEDULE, BACKUP_CHECKPOINT_INTERVAL, BACKUP_RETENTION_WINDOW,
            SECONDARY_INDEX_PREFIX, ZEEBE_RECORD_INDEX_PREFIX);
    private static final List<String> actuatorKeys = List.of("contexts",
            "Camunda",
            "beans",
            "zeebe.broker-io.camunda.application.commons.configuration.BrokerBasedConfiguration$BrokerBasedProperties",
            "data",
            "backup");

    static {
        Map<String, List<String>> environment = new LinkedHashMap<>();
        for (ParameterDefinition definition : PARAMETERS) {
            environment.put(definition.name(), definition.actuatorNames());
        }
        ENVIRONMENT = Collections.unmodifiableMap(environment);
    }

    /* ******************************************************************** */
    /*  The values of the orchestration cluster                              */
    /* ******************************************************************** */

    private final Logger logger = LoggerFactory.getLogger(OrchestrationParameter.class);
    private final ParameterFactory parameterFactory;
    private final BlueberryConfig blueberryConfig;
    private final AccessActuator accessActuator;
    private long lastTimeLoadedParameter = 0;
    public OrchestrationParameter(ParameterFactory parameterFactory, BlueberryConfig blueberryConfig, AccessActuator accessActuator) {
        this.parameterFactory = parameterFactory;
        this.blueberryConfig = blueberryConfig;
        this.accessActuator = accessActuator;
    }

    /**
     * The values of the variables CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_* read in /actuator/env
     */
    static ParameterFactory.ResultParameter fullFillFromEnvironment(ParameterFactory.ResultParameter resultParameter,
                                                                    Map<String, String> values) {
        String store = values.get(CONTAINER_CONTAINERTYPE.name());
        resultParameter.parameters.put(CONTAINER_CONTAINERTYPE.name(), store);
        if (STORE_GCS.equalsIgnoreCase(store)) {
            putIfPresent(resultParameter, CONTAINER_BUCKETNAME, values.get("container.gcs.bucketName"));
            putIfPresent(resultParameter, CONTAINER_BASEPATH, values.get("container.gcs.basePath"));
        }
        if (STORE_S3.equalsIgnoreCase(store)) {
            putIfPresent(resultParameter, CONTAINER_BUCKETNAME, values.get("container.s3.bucketName"));
            putIfPresent(resultParameter, CONTAINER_BASEPATH, values.get("container.s3.basePath"));
        }
        if (STORE_AZURE.equalsIgnoreCase(store)) {
            putIfPresent(resultParameter, CONTAINER_BUCKETNAME, values.get("container.azure.containerName"));
            putIfPresent(resultParameter, CONTAINER_BASEPATH, values.get("container.azure.basePath"));
        }
        return resultParameter;
    }

    private static void putIfPresent(ParameterFactory.ResultParameter resultParameter, String key, String value) {
        if (value != null && !value.isBlank()) {
            resultParameter.parameters.put(key, value);
        }
    }

    /**
     * Load all the parameters of the cluster: the value of /actuator/env of Zeebe, or, when the actuator can't be reached or does not
     * give it, the one of blueberry.orchestrationConfig in the application.yaml.
     */
    @PostConstruct
    public void refresh() {
        if (parameterFactory.getParameters(BackupConnectInt.COMPONENT.ZEEBE).isEmpty()
                || System.currentTimeMillis() - lastTimeLoadedParameter > 10 * 60 * 1000) {
            forceRefresh();
        }
    }

    /**
     * Load the parameters of the cluster now, whatever the age of the ones in the cache
     */
    public void forceRefresh() {
        lastTimeLoadedParameter = System.currentTimeMillis();
        parameterFactory.loadParameterViaActuator(BackupConnectInt.COMPONENT.ZEEBE, PARAMETERS,
                blueberryConfig.getZeebeActuatorUrl() + "/actuator/env", CONFIG_PREFIX);
    }

    /**
     * @return the parameter (value and origin), null if the name is unknown
     */
    public Parameter getParameter(String parameterName) {
        return parameterFactory.getParameter(BackupConnectInt.COMPONENT.ZEEBE, parameterName);
    }

    public Parameter getParameter(ParameterDefinition definition) {
        return parameterFactory.getParameter(BackupConnectInt.COMPONENT.ZEEBE, definition);
    }

    public Object getParameterValue(ParameterDefinition definition) {
        return parameterFactory.getParameterValue(BackupConnectInt.COMPONENT.ZEEBE, definition);
    }

    public Object getParameterValue(String parameterName) {
        return parameterFactory.getParameterValue(BackupConnectInt.COMPONENT.ZEEBE, parameterName);
    }

    public String getParameterString(ParameterDefinition definition) {
        return parameterFactory.getParameterString(BackupConnectInt.COMPONENT.ZEEBE, definition);
    }

    public String getParameterString(String parameterName) {
        return parameterFactory.getParameterString(BackupConnectInt.COMPONENT.ZEEBE, parameterName);
    }

    /**
     * @return all the parameters of the cluster
     */
    public List<Parameter> getParameters() {
        return parameterFactory.getParameters(BackupConnectInt.COMPONENT.ZEEBE);
    }

    /**
     * The backup mode of the cluster, from the parameter backupContinuous
     *
     * @return CONTINUOUS, MANUAL, or UNKNOWN if the cluster does not say
     */
    public BackupMode getBackupContinuous() {
        String continuous = parameterFactory.getParameterString(BackupConnectInt.COMPONENT.ZEEBE, BACKUP_CONTINUOUS);
        return continuous.isEmpty() ? BackupMode.UNKNOWN : Boolean.parseBoolean(continuous) ? BackupMode.CONTINUOUS : BackupMode.MANUAL;
    }

    /**
     * @return the type of the secondary storage of the cluster (elasticsearch, opensearch, rdbms), empty if it is unknown
     */
    public String getSecondaryStorage() {
        return parameterFactory.getParameterString(BackupConnectInt.COMPONENT.ZEEBE, SECONDARY_STORAGE);
    }

    /**
     * @return the urls of the Elasticsearch or OpenSearch nodes of the secondary storage (the actuator, else
     * blueberry.orchestrationConfig.secondaryStorage.elasticsearch.urls), separated by a comma. Empty if the list does not exist
     */
    public List<String> getSecondaryStorageUrls() {
        String value = parameterFactory.getParameterString(BackupConnectInt.COMPONENT.ZEEBE, SECONDARY_STORAGE_URLS);
        List<String> urls = new java.util.ArrayList<>();
        for (String url : value.split("[,;\\s]+")) {
            if (!url.isBlank()) {
                urls.add(url.trim());
            }
        }
        return urls;
    }

    /**
     * @return the prefix of the indices of the secondary storage (Elasticsearch, OpenSearch), empty when there is none
     */
    public String getSecondaryIndexPrefix() {
        return parameterFactory.getParameterString(BackupConnectInt.COMPONENT.ZEEBE, SECONDARY_INDEX_PREFIX).trim();
    }

    /**
     * @return the prefix of the indices of the Zeebe records: the actuator, else the configuration, else zeebe-record. Never empty
     */
    public String getZeebeRecordIndexPrefix() {
        String prefix = parameterFactory.getParameterString(BackupConnectInt.COMPONENT.ZEEBE, ZEEBE_RECORD_INDEX_PREFIX).trim();
        return prefix.isEmpty() ? DEFAULT_ZEEBE_RECORD_INDEX_PREFIX : prefix;
    }

    /**
     * @return the JDBC url of the secondary storage when its type is rdbms, in lower case, empty if there is none
     */
    public String getSecondaryStorageRdbmsUrl() {
        return parameterFactory.getParameterString(BackupConnectInt.COMPONENT.ZEEBE, SECONDARY_STORAGE_RDBMS_URL).toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * The name of the database of the secondary storage when its type is rdbms, read in the JDBC url of the cluster
     * (jdbc:postgresql://host:5432/camunda_secondary, jdbc:sqlserver://host:1433;databaseName=camunda_secondary).
     *
     * @return the name, empty if the type is not rdbms or if the url does not give it
     */
    public String getSecondaryStorageDatabaseName() {
        if (!"rdbms".equalsIgnoreCase(getSecondaryStorage())) {
            return "";
        }
        String url = parameterFactory.getParameterString(BackupConnectInt.COMPONENT.ZEEBE, SECONDARY_STORAGE_RDBMS_URL).trim();
        return databaseNameOfJdbcUrl(url);
    }

    /**
     * @return the database of a JDBC url, empty if it is not there
     */
    static String databaseNameOfJdbcUrl(String url) {
        if (url == null || !url.toLowerCase(java.util.Locale.ROOT).startsWith("jdbc:")) {
            return "";
        }
        // SQL Server style: ...;databaseName=camunda;  (or database=)
        java.util.regex.Matcher property = java.util.regex.Pattern.compile("[;?&](?:databaseName|database)=([^;&]+)", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(url);
        if (property.find()) {
            return property.group(1);
        }
        // PostgreSQL, MySQL style: jdbc:postgresql://host:5432/database?options
        java.util.regex.Matcher path = java.util.regex.Pattern.compile("^jdbc:[^:]+://[^/;?]+/([^/;?]+)").matcher(url);
        return path.find() ? path.group(1) : "";
    }

    /**
     * The name of the implementation of the secondary storage: the type (elasticsearch, opensearch), or for rdbms the vendor of the JDBC url
     * (postgres, sqlserver). This is the name the storages of Blueberry answer to.
     *
     * @return the name, empty if it is unknown
     */
    public String getSecondaryStorageName() {
        String type = getSecondaryStorage();
        return "rdbms".equalsIgnoreCase(type) ? getSecondaryStorageKind() : type;
    }

    /* ******************************************************************** */
    /*  The container of the backups: what the rules check                    */
    /* ******************************************************************** */

    /**
     * The vendor of the database when the secondary storage is rdbms, read in the JDBC url of the cluster
     * (jdbc:postgresql: gives postgres, jdbc:sqlserver: gives sqlserver...).
     *
     * @return the vendor, empty if the type is not rdbms, or if the JDBC url is not readable
     */
    public String getSecondaryStorageKind() {
        if (!"rdbms".equalsIgnoreCase(getSecondaryStorage())) {
            return ""; // unknown type
        }
        String url = getSecondaryStorageRdbmsUrl();
        if (url.startsWith("jdbc:postgresql:")) {
            return "postgres";
        }
        if (url.startsWith("jdbc:sqlserver:")) {
            return "sqlserver";
        }
        // mysql, mariadb, oracle, h2...: the vendor of the url, without an implementation in Blueberry
        return url.startsWith("jdbc:") ? url.substring(5, url.indexOf(':', 5) > 0 ? url.indexOf(':', 5) : url.length()) : "";
    }

    /**
     * The values of the parameters of the cluster, by name
     *
     * @param origin only the parameters with this origin (null: all of them); a parameter without value is ignored
     */
    private Map<String, String> valuesOf(Parameter.Origin origin) {
        Map<String, String> values = new HashMap<>();
        for (Parameter parameter : getParameters()) {
            if (parameter.getValue() != null && (origin == null || parameter.getOrigin() == origin)) {
                values.put(parameter.getName(), String.valueOf(parameter.getValue()));
            }
        }
        return values;
    }

    public ParameterFactory.ResultParameter accessParameters() {

        // The rule asks the state of the cluster now: the parameters are loaded again
        refresh();
        // What the last load gave is kept by the factory, not here
        ParameterFactory.LoadResult environment = parameterFactory.getLoadResult(BackupConnectInt.COMPONENT.ZEEBE);
        if (environment == null) {
            environment = new ParameterFactory.LoadResult(false, false, "", Map.of());
        }

        // 1. The environment of Zeebe: the variables CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_* (/actuator/env)
        Map<String, String> fromActuator = valuesOf(Parameter.Origin.ACTUATOR);
        if (fromActuator.containsKey(CONTAINER_CONTAINERTYPE.name())) {
            ParameterFactory.ResultParameter fromEnvironment = new ParameterFactory.ResultParameter();
            fromEnvironment.accessActuator = true;
            fromEnvironment.envReachable = true;
            fromEnvironment.info = "Read in the environment of Zeebe (" + blueberryConfig.getZeebeActuatorUrl() + "/actuator/env)";
            return fullFillFromEnvironment(fromEnvironment, fromActuator);
        }

        // 2. The configuration properties of the broker, 3. the configuration of Blueberry
        ParameterFactory.ResultParameter resultParameter = new ParameterFactory.ResultParameter();
        resultParameter.envReachable = environment.reachable();
        resultParameter.masked = environment.masked();
        String environmentNote = environment.note().isEmpty()
                ? "The variable " + ENV_PREFIX + "STORE is not defined in the environment of Zeebe."
                : environment.note();
        Map<String, Object> actuator;
        String actuatorUrl = blueberryConfig.getZeebeActuatorUrl() + "/actuator/configprops";
        try {
            actuator = accessActuator.accessActuator(BackupConnectInt.COMPONENT.ZEEBE, actuatorUrl);
            resultParameter.accessActuator = true;
            resultParameter = fullFillFromActuator(resultParameter, actuator);
            if (!resultParameter.accessActuator) {
                // configprops answers, but the broker properties are not where this version puts them
                resultParameter.info = environmentNote + " " + resultParameter.info + " The values of the Blueberry configuration are used.";
                resultParameter = fullFillFromConfiguration(resultParameter);
            }
            return resultParameter;
        } catch (Exception e) {
            logger.info("Can't access actuator ZEEBE via URL[{}] : ", actuatorUrl, e);
            resultParameter.accessActuator = false;
            resultParameter.info = environmentNote + " Can't access actuator ZEEBE on " + actuatorUrl + " : " + e.getMessage()
                    + " The values of the Blueberry configuration are used.";
            resultParameter = fullFillFromConfiguration(resultParameter);
        }
        return resultParameter;
    }

    private ParameterFactory.ResultParameter fullFillFromActuator(ParameterFactory.ResultParameter resultParameter,
                                                                  Map<String, Object> actuator) {

        Object properties = accessActuator.extractFromActuator(actuator,
                List.of("contexts",
                        "Camunda",
                        "beans",
                        "zeebe.broker-io.camunda.application.commons.configuration.BrokerBasedConfiguration$BrokerBasedProperties",
                        "properties",
                        "data",
                        "backup"));
        if (properties == null || !(properties instanceof Map)) {
            logger.info("Can't extract properties from actuator, no values from {}", String.join("/", actuatorKeys));
            resultParameter.info = "Can't extract properties from actuator, no values from " + String.join("/", actuatorKeys);
            resultParameter.accessActuator = false;
            return resultParameter;
        }
        Map<String, Object> propertiesMap = (Map<String, Object>) properties;
        Object store = propertiesMap.get("store");
        resultParameter.parameters.put(CONTAINER_CONTAINERTYPE.name(), store);

        if (STORE_GCS.equalsIgnoreCase(String.valueOf(store))) {
            Map<String, Object> gcsProperties = (Map<String, Object>) propertiesMap.get("gcs");
            resultParameter.parameters.put(CONTAINER_BUCKETNAME, gcsProperties == null ? null : gcsProperties.get("bucketName"));
            resultParameter.parameters.put(CONTAINER_BASEPATH, gcsProperties == null ? null : gcsProperties.get("basePath"));
        }
        if (STORE_S3.equalsIgnoreCase(String.valueOf(store))) {
            Map<String, Object> gcsProperties = (Map<String, Object>) propertiesMap.get("s3");
            resultParameter.parameters.put(CONTAINER_BUCKETNAME, gcsProperties == null ? null : gcsProperties.get("bucketName"));
            resultParameter.parameters.put(CONTAINER_BASEPATH, gcsProperties == null ? null : gcsProperties.get("basePath"));
        }
        if (STORE_AZURE.equalsIgnoreCase(String.valueOf(store))) {
            Map<String, Object> gcsProperties = (Map<String, Object>) propertiesMap.get("azure");
            resultParameter.parameters.put(CONTAINER_BUCKETNAME, gcsProperties == null ? null : gcsProperties.get("containerName"));
            resultParameter.parameters.put(CONTAINER_BASEPATH, gcsProperties == null ? null : gcsProperties.get("basePath"));
        }
        return resultParameter;
    }

    private ParameterFactory.ResultParameter fullFillFromConfiguration(ParameterFactory.ResultParameter resultParameter) {
        // the parameters loaded: the actuator, then blueberry.orchestrationConfig
        Map<String, String> values = valuesOf(null);
        values.putIfAbsent(CONTAINER_CONTAINERTYPE.name(), "");
        return fullFillFromEnvironment(resultParameter, values);
    }

    public enum BackupMode {CONTINUOUS, MANUAL, UNKNOWN}
}
