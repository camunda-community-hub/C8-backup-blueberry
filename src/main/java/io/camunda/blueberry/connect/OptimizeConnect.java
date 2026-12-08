package io.camunda.blueberry.connect;

import io.camunda.blueberry.config.BlueberryConfig;
import io.camunda.blueberry.connect.cluster.ClusterConnect;
import io.camunda.blueberry.connect.cluster.ClusterFactory;
import io.camunda.blueberry.connect.secondary.ElasticSearchConnect;
import io.camunda.blueberry.connect.toolbox.WebActuator;
import io.camunda.blueberry.exception.BackupException;
import io.camunda.blueberry.exception.OperationException;
import io.camunda.blueberry.operation.OperationLog;
import io.camunda.blueberry.platform.componentconfig.OptimizeParameter;
import io.camunda.blueberry.platform.componentconfig.Parameter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.List;

@Component
public class OptimizeConnect implements BackupConnectInt {

    /**
     * The result of the question to the actuator is kept some seconds: isActive() is asked often
     */
    private static final long CACHE_MILLIS = 10_000;
    private final BlueberryConfig blueberryConfig;
    private final RestTemplate restTemplate;
    private final WebActuator webActuator;
    private final ClusterFactory clusterFactory;
    Logger logger = LoggerFactory.getLogger(OptimizeConnect.class.getName());
    private volatile boolean reachable;
    private volatile long reachableTime;
    // Not in the constructor: without them the default prefix is used, and the restore of the indices is refused
    @Autowired(required = false)
    private OptimizeParameter optimizeParameter;
    @Autowired(required = false)
    @Lazy
    private ElasticSearchConnect elasticSearchConnect;
    /**
     * The prefix read in the actuator of Optimize, kept for the time it does not answer (the restore stops Optimize)
     */
    private Parameter indexPrefixFromActuator;

    public OptimizeConnect(BlueberryConfig blueberryConfig, RestTemplate restTemplate, ClusterFactory clusterFactory) {
        webActuator = new WebActuator(restTemplate);
        this.clusterFactory = clusterFactory;

        this.blueberryConfig = blueberryConfig;
        this.restTemplate = restTemplate;
    }

    public void connection() {
    }

    public boolean isConnected() {
        return webActuator.isConnected(COMPONENT.OPTIMIZE, blueberryConfig.getOptimizeActuatorUrl() + "/actuator");
    }

    /**
     * @return true if Blueberry can ask Optimize: an URL is set (blueberry.optimizeActuatorUrl), and it is not the URL of Zeebe
     * (Optimize has no actuator of its own at the URL of Zeebe)
     */
    public boolean hasActuatorUrl() {
        String url = blueberryConfig.getOptimizeActuatorUrl();
        if (url == null || url.isBlank() || "@null".equals(url)) {
            return false;
        }
        String zeebeUrl = blueberryConfig.getZeebeActuatorUrl();
        return zeebeUrl == null || !url.trim().replaceAll("/+$", "").equalsIgnoreCase(zeebeUrl.trim().replaceAll("/+$", ""));
    }

    /**
     * Ask the cluster: does Optimize answer on its actuator?
     */
    public boolean isReachable() {
        if (!hasActuatorUrl()) {
            return false;
        }
        if (System.currentTimeMillis() - reachableTime < CACHE_MILLIS) {
            return reachable;
        }
        boolean answer;
        try {
            answer = isConnected();
        } catch (Exception e) {
            answer = false;
        }
        reachable = answer;
        reachableTime = System.currentTimeMillis();
        return answer;
    }

    /**
     * Is Optimize part of the cluster? The cluster first: if Optimize answers on its actuator, it is there, even if
     * blueberry.optimize.enabled is false. If it does not answer, the configuration (blueberry.optimize.enabled) decides.
     */
    @Override
    public boolean isActive() {
        return hasActuatorUrl() && (isReachable() || blueberryConfig.isOptimizeEnabled());
    }

    /**
     * @return where the answer of isActive() comes from: actuator (Optimize answers), else config
     */
    public String getPresenceOrigin() {
        return isReachable() ? "actuator" : "config";
    }

    /**
     * Return the connection information plus information on the way to connect, in order to give back more feedback
     *
     * @return
     */
    public ConnectionInfo isConnectedInformation() {
        return new ConnectionInfo(isConnected(), "Url Connection [" + blueberryConfig.getOptimizeActuatorUrl() + "/actuator]");
    }

    public COMPONENT getComponent() {
        return COMPONENT.OPTIMIZE;
    }

    /**
     * @return where the answer of isActive() was read: the actuator of Optimize, or the configuration
     */
    public String getPresenceCommand() {
        return isReachable() ? "actuator:" + blueberryConfig.getOptimizeActuatorUrl() + "/actuator" : "config:blueberry.optimize.enabled";
    }

    /**
     * The prefix of the indices of Optimize (CAMUNDA_OPTIMIZE_ELASTICSEARCH_SETTINGS_INDEX_PREFIX): the actuator of Optimize, else the last
     * value read when it answered (Optimize is stopped by the restore), else blueberry.orchestrationConfig.optimize.optimizeIndexPrefix, else optimize (when it is empty).
     */
    public synchronized Parameter getIndexPrefixParameter() {
        if (optimizeParameter != null && hasActuatorUrl()) {
            try {
                optimizeParameter.refresh();
                Parameter parameter = optimizeParameter.getParameter(OptimizeParameter.OPTIMIZE_INDEX_PREFIX);
                if (parameter != null && parameter.getOrigin() == Parameter.Origin.ACTUATOR && parameter.getValue() instanceof String prefix && !prefix.isBlank()) {
                    indexPrefixFromActuator = parameter;
                    return parameter;
                }
                if (indexPrefixFromActuator == null && parameter != null && parameter.getValue() instanceof String prefix && !prefix.isBlank()) {
                    return parameter;
                }
            } catch (Exception e) {
                logger.debug("The actuator of Optimize does not answer: {}", e.getMessage());
            }
        }
        if (indexPrefixFromActuator != null) {
            return indexPrefixFromActuator;
        }
        return new Parameter(OptimizeParameter.OPTIMIZE_INDEX_PREFIX, OptimizeParameter.DEFAULT_OPTIMIZE_INDEX_PREFIX, Parameter.Origin.CONFIG);
    }

    /**
     * @return the prefix of the indices of Optimize, never empty
     */
    public String getIndexPrefix() {
        return getIndexPrefixParameter().getValueString();
    }

    /**
     * The index templates of Optimize and of the Zeebe records exist (documentation of the restore, 1. Restore templates). Blueberry does not create them.
     */
    public void checkTemplates(OperationLog operationLog) throws OperationException {
        elasticsearch().checkOptimizeTemplates(getIndexPrefix(), operationLog);
    }

    /**
     * The backup has the snapshots of Optimize and of the Zeebe records. Nothing is changed.
     */
    public void checkRestorable(long backupId, OperationLog operationLog) throws OperationException {
        elasticsearch().checkOptimizeRestorable(backupId, operationLog);
    }

    /**
     * Restore Optimize and the Zeebe records, which Optimize reads: delete their indices, restore their snapshots (documentation of the restore,
     * 3. Delete all indices, 4. Restore the snapshots). Optimize is stopped.
     */
    public void restore(long backupId, OperationLog operationLog) throws OperationException {
        operationLog.info(COMPONENT.OPTIMIZE, "Restore Optimize and the Zeebe records: prefix of Optimize [" + getIndexPrefix() + "]");
        elasticsearch().restoreOptimizeIndex(backupId, getIndexPrefix(), operationLog);
    }

    private ElasticSearchConnect elasticsearch() throws OperationException {
        if (elasticSearchConnect == null) {
            throw new OperationException(OperationException.BLUEBERRYERRORCODE.CHECK, 400, "Elasticsearch unknown",
                    "Optimize and the Zeebe records are in Elasticsearch (blueberry.elasticsearchUrl): it is not available.");
        }
        return elasticSearchConnect;
    }

    /**
     * Stop Optimize (the restore needs it): Kubernetes scales its Deployment down, Docker stops its container,
     * see blueberry.cluster.type. The REST API of Camunda can't do it.
     *
     * @return the number of replicas before the stop (0 if Optimize was already stopped), to give to {@link #start(int, OperationLog)}
     */
    public int stop(OperationLog operationLog) throws OperationException {
        return cluster().stopOptimize(operationLog);
    }

    /**
     * Start Optimize again, after {@link #stop(OperationLog)}. Nothing is done if replicas is 0.
     */
    public void start(int replicas, OperationLog operationLog) throws OperationException {
        cluster().startOptimize(replicas, operationLog);
    }

    private ClusterConnect cluster() throws OperationException {
        ClusterConnect cluster = clusterFactory == null ? null : clusterFactory.getCluster();
        if (cluster == null) {
            throw new OperationException(OperationException.BLUEBERRYERRORCODE.CHECK, 400, "Cluster type unknown",
                    "blueberry.cluster.type is [" + (clusterFactory == null ? "" : clusterFactory.getConfiguredType()) + "]. Supported: "
                            + (clusterFactory == null ? "" : String.join(", ", clusterFactory.getSupportedNames())));
        }
        return cluster;
    }


    public BackupOperation backup(Long backupId, OperationLog operationLog) throws BackupException {
        BackupOperation started = webActuator.startBackup(BackupConnectInt.COMPONENT.OPTIMIZE, backupId, blueberryConfig.getOptimizeActuatorUrl(), operationLog);
        if (!started.isOk()) {
            return started;
        }
        // Optimize accepts the request and takes its snapshots in the background: if they fail, finish here
        return webActuator.confirmBackupCreated(BackupConnectInt.COMPONENT.OPTIMIZE, backupId, blueberryConfig.getOptimizeActuatorUrl(), operationLog, started);
    }

    public BackupConnectInt.BackupOperation waitBackup(Long backupId, OperationLog operationLog) {
        return webActuator.waitBackup(BackupConnectInt.COMPONENT.OPTIMIZE, backupId, blueberryConfig.getOptimizeActuatorUrl(), operationLog);
    }

    @Override
    public List<BackupInfo> getListBackups() throws OperationException {
        return webActuator.getListBackups(COMPONENT.OPTIMIZE, getUrlListBackup());
    }

    /**
     * Delete the backup of Optimize: DELETE {actuator}/actuator/backups/{backupId}, then the snapshots of Optimize and of the Zeebe records in
     * Elasticsearch. Optimize not in the cluster, or without this backup (404): nothing to delete.
     */
    @Override
    public void deleteBackup(long backupId, OperationLog operationLog) throws OperationException {
        if (!isActive()) {
            return;
        }
        if (hasActuatorUrl() && isReachable()) {
            String url = blueberryConfig.getOptimizeActuatorUrl() + "/actuator/backups/" + backupId;
            try {
                restTemplate.exchange(url, org.springframework.http.HttpMethod.DELETE, org.springframework.http.HttpEntity.EMPTY, String.class);
                operationLog.info(COMPONENT.OPTIMIZE, "The Optimize backup " + backupId + " is deleted");
            } catch (org.springframework.web.client.HttpStatusCodeException e) {
                if (e.getStatusCode().value() == 404) {
                    operationLog.info(COMPONENT.OPTIMIZE, "Optimize has no backup " + backupId + ": nothing to delete");
                } else {
                    throw new OperationException(OperationException.BLUEBERRYERRORCODE.CHECK, e.getStatusCode().value(), "Optimize backup not deleted",
                            "DELETE " + url + " answered " + e.getStatusCode().value() + " " + e.getResponseBodyAsString());
                }
            } catch (Exception e) {
                throw new OperationException(OperationException.BLUEBERRYERRORCODE.CHECK, 500, "Optimize backup not deleted",
                        "DELETE " + url + " failed: " + e.getMessage());
            }
        }
        if (elasticSearchConnect != null) {
            elasticSearchConnect.deleteOptimizeBackup(backupId, operationLog);
        }
    }

    @Override
    public String getUrlListBackup() {
        return blueberryConfig.getOptimizeActuatorUrl() + "/actuator/backups";
    }
}


