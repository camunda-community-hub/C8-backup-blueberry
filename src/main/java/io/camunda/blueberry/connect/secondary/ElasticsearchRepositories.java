package io.camunda.blueberry.connect.secondary;

import io.camunda.blueberry.platform.componentconfig.OptimizeParameter;
import io.camunda.blueberry.platform.componentconfig.ParameterDefinition;
import io.camunda.blueberry.platform.componentconfig.OrchestrationParameter;
import io.camunda.blueberry.config.BlueberryConfig;
import io.camunda.blueberry.platform.componentconfig.ParameterFactory;
import io.camunda.blueberry.platform.componentconfig.Parameter;
import org.slf4j.Logger;
import java.util.List;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The names of the Elasticsearch snapshot repositories, as {@link Parameter}: the value, the name of the parameter that gave it,
 * and its origin (ACTUATOR or CONFIG). One rule, for the backup and for the restore: the value declared by the cluster
 * (the actuator), else the configuration of Blueberry.
 * <ul>
 *   <li>Zeebe records (and the history backup): the parameter backupRepositoryName of the orchestration cluster
 *   (CAMUNDA_DATA_SECONDARYSTORAGE_ELASTICSEARCH_BACKUP_REPOSITORYNAME in the actuator of Zeebe, else
 *   blueberry.orchestrationConfig.secondaryStorage.elasticsearch.backup.repositoryName, else blueberry.secondarystorage.elasticsearch.zeebeRecordRepository)</li>
 *   <li>Optimize: CAMUNDA_OPTIMIZE_BACKUP_REPOSITORY_NAME in the actuator of Optimize, else blueberry.optimize.optimizeRepository</li>
 * </ul>
 * Optimize is stopped by the restore, and its actuator no longer answers: the value read before is kept (see {@link #refresh()}).
 */
@Component
public class ElasticsearchRepositories {

    private final BlueberryConfig blueberryConfig;
    private final OrchestrationParameter orchestrationParameter;
    private final OptimizeParameter optimizeParameter;
    private final Logger logger = LoggerFactory.getLogger(ElasticsearchRepositories.class);

    /**
     * The repository of Optimize read in its actuator, kept for the time it does not answer
     */
    private Parameter optimizeFromActuator;

    /**
     * The repository of the Zeebe records when the cluster does not give the repository: blueberry.secondarystorage.elasticsearch.zeebeRecordRepository
     */
    private static final ParameterDefinition ZEEBE_RECORD_REPOSITORY = new ParameterDefinition(List.of(), "elasticsearch.zeebeRecordRepository");

    public ElasticsearchRepositories(BlueberryConfig blueberryConfig, OrchestrationParameter orchestrationParameter, OptimizeParameter optimizeParameter) {
        this.blueberryConfig = blueberryConfig;
        this.orchestrationParameter = orchestrationParameter;
        this.optimizeParameter = optimizeParameter;
    }

    /**
     * Read the names now: the restore calls it before Optimize is stopped.
     */
    public void refresh() {
        optimize();
        zeebeRecord();
    }

    /**
     * The repository of the Zeebe records (and of the history backup). The name of the parameter is the variable of the cluster
     * (ACTUATOR), or the key of the configuration (CONFIG)
     */
    public Parameter zeebeRecord() {
        ParameterDefinition definition = OrchestrationParameter.BACKUP_REPOSITORY_NAME;
        Parameter parameter = orchestrationParameter.getParameter(definition);
        if (parameter != null && parameter.getValue() != null && !parameter.getValueString().isBlank()) {
            return parameter;
        }
        return new Parameter(ZEEBE_RECORD_REPOSITORY, blueberryConfig.getZeebeRecordRepository(), Parameter.Origin.CONFIG);
    }

    /**
     * The repository of Optimize
     */
    public synchronized Parameter optimize() {
        String url = blueberryConfig.getOptimizeActuatorUrl();
        if (url != null && !url.isBlank()) {
            try {
                optimizeParameter.refresh();
                Parameter parameter = optimizeParameter.getParameter(OptimizeParameter.OPTIMIZE_REPOSITORY);
                if (parameter.getOrigin() == Parameter.Origin.ACTUATOR && parameter.getValue() instanceof String repository && !repository.isBlank()) {
                    optimizeFromActuator = parameter;
                    return optimizeFromActuator;
                }
            } catch (Exception e) {
                logger.debug("The actuator of Optimize does not answer: {}", e.getMessage());
            }
        }
        if (optimizeFromActuator != null) {
            // Optimize is stopped: the value read when it was running
            return optimizeFromActuator;
        }
        return new Parameter(OptimizeParameter.OPTIMIZE_REPOSITORY, blueberryConfig.getOptimizeRepository(), Parameter.Origin.CONFIG);
    }
}

