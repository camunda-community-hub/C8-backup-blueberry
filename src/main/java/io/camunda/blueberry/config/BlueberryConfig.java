package io.camunda.blueberry.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

@ConfigurationProperties(value = "blueberry")
@Component
public class BlueberryConfig {
    /** Key of the configuration of Blueberry */
    public static final String KEY_OPTIMIZE_ACTUATOR_URL = "blueberry.optimizeActuatorUrl";
    /** Key of the configuration of Blueberry */
    public static final String KEY_ELASTICSEARCH_URL = "blueberry.elasticsearchurl";
    /** Key of the configuration of Blueberry */
    public static final String KEY_ELASTICSEARCH_ENABLED = "blueberry.secondarystorage.elasticsearch.enabled";
    /** Key of the configuration of Blueberry */
    public static final String KEY_OPTIMIZE_ENABLED = "blueberry.optimize.enabled";
    /** Key of the configuration of Blueberry */
    public static final String KEY_CLUSTER_TYPE = "blueberry.cluster.type";


    public final static String CONFIG_BACKUPSECONDARYSTORAGE = "blueberry.secondarystorage.backup";
    @Value("${" + KEY_OPTIMIZE_ACTUATOR_URL + ":@null}")
    private String optimizeActuatorUrl;
    @Value("${blueberry.zeebeActuatorUrl:http://localhost:9600}")
    private String zeebeActuatorUrl;
    /**
     * The url contains a placeholder {BROKERID}, for example "http://camunda-zeebe-{{BROKERID}:9600" or "http://camunda-zeebe:960{{BROKERID}" to use portfoward.
     * When it is not set, it is blueberry.zeebeActuatorUrl: a single broker, or one service which answers for all of them (Docker Compose).
     */
    @Value("${blueberry.zeebeActuatorPodUrl:${blueberry.zeebeActuatorUrl:http://localhost:9600}}")
    private String zeebeActuatorPodUrl;
    @Value("${" + KEY_ELASTICSEARCH_URL + ":http://localhost:9200}")
    private String elasticsearchUrl;
    /**
     * true: the zeebe-record indices are backed up in Elasticsearch (secondary storage). false: ignored
     */
    @Value("${" + KEY_ELASTICSEARCH_ENABLED + ":false}")
    private boolean elasticsearchEnabled;
    /**
     * Base url of the Zeebe REST API (/v2/...). Empty: the rest address of the Camunda client is used
     * (camunda.client.zeebe.rest-address)
     */
    @Value("${blueberry.zeebeRestUrl:}")
    private String zeebeRestUrl;
    /**
     * Basic authentication of the REST API. Same values as the Camunda client by default
     */
    @Value("${blueberry.zeebeRestUsername:${camunda.client.auth.username:}}")
    private String zeebeRestUsername;
    @Value("${blueberry.zeebeRestPassword:${camunda.client.auth.password:}}")
    private String zeebeRestPassword;
    /**
     * false: Optimize is not part of the cluster, it is ignored (no connection, no backup, no rule)
     */
    @Value("${" + KEY_OPTIMIZE_ENABLED + ":true}")
    private boolean optimizeEnabled;
    /**
     * blueberry.secondarystorage.backup: back up the secondary storage of the cluster (Elasticsearch, a database)
     */
    @Value("${blueberry.secondarystorage.backup:true}")
    private boolean backupSecondaryStorage;

    /**
     * blueberry.cluster.type: where Optimize runs, "kubernetes" or "docker". It is stopped during the restore.
     */
    @Value("${" + KEY_CLUSTER_TYPE + ":kubernetes}")
    private String clusterType;

    @Value("${blueberry.cluster.kubernetes.namespace:camunda}")
    private String namespace;

    @Value("${blueberry.cluster.kubernetes.kubeConfig:}")
    private String kubeConfig;

    /**
     * Optional kubectl context name (e.g. kind-camunda-platform-local). Uses ~/.kube/config when kubeConfig is unset.
     */
    @Value("${blueberry.cluster.kubernetes.kubeContext:}")
    private String kubeContext;

    @Value("${blueberry.cluster.kubernetes.helmRelease:camunda}")
    private String kubernetesHelmRelease;

    /**
     * Name of the Optimize Deployment. Empty: the Helm release + "-optimize"
     */
    @Value("${blueberry.cluster.kubernetes.optimizeDeployment:}")
    private String kubernetesOptimizeDeployment;

    @Value("${blueberry.cluster.kubernetes.podDeleteTimeoutSeconds:300}")
    private int kubernetesPodDeleteTimeoutSeconds;

    /**
     * The docker executable
     */
    @Value("${blueberry.cluster.docker.command:docker}")
    private String dockerCommand;

    /**
     * Optional docker host (docker --host), for example tcp://localhost:2375. Empty: the default of the docker command
     */
    @Value("${blueberry.cluster.docker.host:}")
    private String dockerHost;

    /**
     * Every container whose name contains this text is Optimize (docker ps --filter name=...)
     */
    @Value("${blueberry.cluster.docker.optimizeContainerFilter:optimize}")
    private String dockerOptimizeContainerFilter;

    @Value("${blueberry.cluster.docker.stopTimeoutSeconds:60}")
    private int dockerStopTimeoutSeconds;

    @Value("${blueberry.restore.execution:false}")
    private boolean restoreExecution;

    @Value("${blueberry.restore.zeebeRestoreTimeoutSeconds:1800}")
    private int restoreZeebeTimeoutSeconds;


    /**
     * Repository in Elastic search can be created to backup indexes
     */
    @Value("${blueberry.optimize.containerBasePath:optimize}")
    private String optimizeContainerBasePath;

    @Value("${blueberry.secondarystorage.elasticsearch.zeebeRecordContainerBasePath:zeeberecord}")
    private String zeebeRecordContainerBasePath;

    @Value("${blueberry.secondarystorage.elasticsearch.zeebeRecordRepository:camunda_zeebe_records_backup}")
    private String zeebeRecordRepository;

    /**
     * These values are temporary. They should come from the pods
     */
    @Value("${blueberry.optimize.optimizeRepository:}")
    private String optimizeRepository;


    // The containers (type, bucket, directory...) and the secondary storage are parameters of the orchestration cluster:
    // see OrchestrationParameter (the actuator of Zeebe, else blueberry.orchestrationConfig)


    // Getters for general properties
    public String getOptimizeActuatorUrl() {
        return optimizeActuatorUrl;
    }

    public String getZeebeActuatorUrl() {
        return zeebeActuatorUrl;
    }

    public String getZeebeActuatorPodUrl() {
        return zeebeActuatorPodUrl;
    }

    public String getZeebeBrokerActuatorUrl(long brokerId) {
        String actuatorUrl = getZeebeActuatorPodUrl();
        // value is something like "http://camunda-zeebe-{BROKERID}:9600" or "http://camunda-zeebe:960{BROKERID}"
        return actuatorUrl.replaceAll("\\{BROKERID\\}", String.valueOf(brokerId));
    }

    public String getElasticsearchUrl() {
        return elasticsearchUrl;
    }

    /* ******************************************************************** */
    /*  Restore (blueberry.restore.*)                                        */
    /* ******************************************************************** */

    public String getNamespace() {
        return namespace;
    }

    public String getKubeConfig() {
        return kubeConfig == null || kubeConfig.trim().isEmpty() ? null : kubeConfig;
    }

    public String getKubeContext() {
        return kubeContext == null || kubeContext.trim().isEmpty() ? null : kubeContext;
    }

    public String getClusterType() {
        return clusterType;
    }

    public String getKubernetesHelmRelease() {
        return kubernetesHelmRelease;
    }

    public String getDockerCommand() {
        return dockerCommand == null || dockerCommand.isBlank() ? "docker" : dockerCommand.trim();
    }

    public String getDockerHost() {
        return dockerHost == null || dockerHost.isBlank() ? null : dockerHost.trim();
    }

    public String getDockerOptimizeContainerFilter() {
        return dockerOptimizeContainerFilter == null || dockerOptimizeContainerFilter.isBlank() ? "optimize" : dockerOptimizeContainerFilter.trim();
    }

    public int getDockerStopTimeoutSeconds() {
        return dockerStopTimeoutSeconds;
    }

    /**
     * @return the Deployment of Optimize: blueberry.cluster.kubernetes.optimizeDeployment, else the Helm release + "-optimize"
     */
    public String getKubernetesOptimizeDeployment() {
        return kubernetesOptimizeDeployment == null || kubernetesOptimizeDeployment.isBlank()
                ? kubernetesHelmRelease + "-optimize" : kubernetesOptimizeDeployment.trim();
    }

    public int getKubernetesPodDeleteTimeoutSeconds() {
        return kubernetesPodDeleteTimeoutSeconds;
    }

    /**
     * blueberry.restore.execution: true to let Blueberry run the restore (it deletes data). False: the restore is only described.
     */
    public boolean isRestoreExecutionEnabled() {
        return restoreExecution;
    }

    /**
     * Time allowed to the restore of Zeebe, in seconds (the recovery mode, the restore, the return to the processing mode)
     */
    public int getRestoreZeebeTimeoutSeconds() {
        return restoreZeebeTimeoutSeconds;
    }

    public boolean isElasticsearchEnabled() {
        return elasticsearchEnabled;
    }

    /**
     * blueberry.secondarystorage.backup: true to back up the secondary storage of the cluster. Default true.
     */
    public boolean getBackupSecondaryStorage() {
        return backupSecondaryStorage;
    }

    public boolean isOptimizeEnabled() {
        return optimizeEnabled;
    }

    public String getZeebeRestUrl() {
        return zeebeRestUrl == null ? "" : zeebeRestUrl.trim();
    }

    public String getZeebeRestUsername() {
        return zeebeRestUsername == null ? "" : zeebeRestUsername;
    }

    public String getZeebeRestPassword() {
        return zeebeRestPassword == null ? "" : zeebeRestPassword;
    }

    public String getZeebeRecordRepository() {
        return zeebeRecordRepository;
    }

    public String getOptimizeContainerBasePath() {
        return optimizeContainerBasePath;
    }

    public String getZeebeRecordContainerBasePath() {
        return zeebeRecordContainerBasePath;
    }

    public String getOptimizeRepository() {
        return optimizeRepository;
    }

    /**
     * Access all configuration variables and return it dynamically.
     *
     * @return map of all variables, value
     */
    public Map<String, Object> getAll() {
        Map<String, Object> values = new HashMap<>();
        for (Field field : this.getClass().getDeclaredFields()) {
            field.setAccessible(true);
            try {
                values.put(field.getName(), field.get(this));
            } catch (IllegalAccessException e) {
                values.put(field.getName(), "ACCESS_DENIED");
            }
        }
        return values;
    }
}


