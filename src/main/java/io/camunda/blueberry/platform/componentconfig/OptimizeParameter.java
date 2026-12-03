package io.camunda.blueberry.platform.componentconfig;

import io.camunda.blueberry.config.BlueberryConfig;
import io.camunda.blueberry.connect.BackupConnectInt;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * The parameters of Optimize: for each of them, how to find it in the actuator of Optimize (/actuator/env) and in the configuration of
 * Blueberry (blueberry.*). The values are read by {@link ParameterFactory#loadParameterViaActuator}.
 * The parameters of the orchestration cluster are in {@link OrchestrationParameter}.
 */
@Component
public class OptimizeParameter {

    public long lastTimeLoadedParameter = 0;
    /**
     * The Elasticsearch snapshot repository of the backup of Optimize. In the actuator of Optimize the variable CAMUNDA_OPTIMIZE_BACKUP_REPOSITORY_NAME,
     * in the configuration of Blueberry blueberry.optimize.optimizeRepository
     */
    public static final ParameterDefinition OPTIMIZE_REPOSITORY = new ParameterDefinition(
            List.of("CAMUNDA_OPTIMIZE_BACKUP_REPOSITORY_NAME"), "optimize.optimizeRepository");

    /**
     * The prefix of the indices of Optimize. In the actuator of Optimize CAMUNDA_OPTIMIZE_ELASTICSEARCH_SETTINGS_INDEX_PREFIX (or _OPENSEARCH_),
     * in the configuration of Blueberry blueberry.orchestrationConfig.optimize.optimizeIndexPrefix (empty: optimize, the default of Optimize)
     */
    public static final ParameterDefinition OPTIMIZE_INDEX_PREFIX = new ParameterDefinition(
            List.of("CAMUNDA_OPTIMIZE_ELASTICSEARCH_SETTINGS_INDEX_PREFIX", "CAMUNDA_OPTIMIZE_OPENSEARCH_SETTINGS_INDEX_PREFIX",
                    "camunda.optimize.elasticsearch.settings.index.prefix", "camunda.optimize.opensearch.settings.index.prefix"), "orchestrationConfig.optimize.optimizeIndexPrefix");
    public static final String DEFAULT_OPTIMIZE_INDEX_PREFIX = "optimize";

    /**
     * All the parameters of Optimize
     */
    public static final List<ParameterDefinition> PARAMETERS = List.of(OPTIMIZE_REPOSITORY, OPTIMIZE_INDEX_PREFIX);

    /**
     * Where the fallback values are in the configuration of Blueberry: blueberry.{blueberryConfig of the parameter}
     */
    public static final String CONFIG_PREFIX = "blueberry.";

    private final ParameterFactory parameterFactory;
    private final BlueberryConfig blueberryConfig;

    public OptimizeParameter(ParameterFactory parameterFactory, BlueberryConfig blueberryConfig) {
        this.parameterFactory = parameterFactory;
        this.blueberryConfig = blueberryConfig;
    }

    /**
     * The parameter (value and origin). On the first call, the parameters of Optimize are loaded if the cache of {@link ParameterFactory}
     * does not know the component yet.
     */
    public synchronized Parameter getParameter(ParameterDefinition definition) {
        if (!parameterFactory.isLoaded(BackupConnectInt.COMPONENT.OPTIMIZE)
                || System.currentTimeMillis() - lastTimeLoadedParameter > 10 * 60 * 1000) {
            lastTimeLoadedParameter = System.currentTimeMillis();
            loadParameters();
        }
        return parameterFactory.getParameter(BackupConnectInt.COMPONENT.OPTIMIZE, definition);
    }

    /**
     * Read the parameters of Optimize again (its actuator may have started or stopped since the last load)
     */
    public synchronized void refresh() {
        if (parameterFactory.getParameters(BackupConnectInt.COMPONENT.OPTIMIZE).isEmpty()) {
            loadParameters();
        }
    }

    /**
     * What the last load gave: is the actuator of Optimize reachable, are its values hidden. Null before the first load
     */
    public synchronized ParameterFactory.LoadResult getLoadResult() {
        return parameterFactory.getLoadResult(BackupConnectInt.COMPONENT.OPTIMIZE);
    }

    /**
     * Load all the parameters of Optimize: the value of the actuator of Optimize (/actuator/env), else the one of the configuration of Blueberry.
     * The values are kept by {@link ParameterFactory}.
     */
    private ParameterFactory.LoadResult loadParameters() {
        return parameterFactory.loadParameterViaActuator(BackupConnectInt.COMPONENT.OPTIMIZE, PARAMETERS,
                blueberryConfig.getOptimizeActuatorUrl() + "/actuator/env", CONFIG_PREFIX);
    }
}
