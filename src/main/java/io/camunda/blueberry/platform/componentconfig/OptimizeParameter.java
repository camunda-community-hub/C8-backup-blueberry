package io.camunda.blueberry.platform.componentconfig;

import java.util.List;

/**
 * The parameters of Optimize: for each of them, how to find it in the actuator of Optimize (/actuator/env) and in the configuration of
 * Blueberry (blueberry.*). The values are read by {@link ParameterValue#loadParameterViaActuator}.
 * The parameters of the orchestration cluster are in {@link OrchestrationParameter}.
 */
public final class OptimizeParameter {
    private OptimizeParameter() {
    }

    /**
     * The Elasticsearch snapshot repository of the backup of Optimize. In the actuator of Optimize the variable CAMUNDA_OPTIMIZE_BACKUP_REPOSITORY_NAME,
     * in the configuration of Blueberry blueberry.optimizeRepository
     */
    public static final ParameterDefinition OPTIMIZE_REPOSITORY = new ParameterDefinition(
            List.of("CAMUNDA_OPTIMIZE_BACKUP_REPOSITORY_NAME"), "optimizeRepository");

    /**
     * All the parameters of Optimize
     */
    public static final List<ParameterDefinition> PARAMETERS = List.of(OPTIMIZE_REPOSITORY);
}
