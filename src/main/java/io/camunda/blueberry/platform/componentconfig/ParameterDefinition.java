package io.camunda.blueberry.platform.componentconfig;

import java.util.List;

/**
 * The definition of a parameter: how to find it in the actuator, and how to find it in the Blueberry configuration. The two
 * names are independent: the actuator calls it camunda.data.secondary-storage.type, the YAML of Blueberry secondaryStorage.
 */
public final class ParameterDefinition {
    private final List<String> actuatorNames;
    private final String blueberryConfig;

    /**
     * @param actuatorNames   the names searched in /actuator/env (the variable, the property): the first one found wins. Empty: the
     *                        parameter does not exist in the cluster, it comes from the configuration only
     * @param blueberryConfig the key in blueberry.orchestrationConfig of the application.yaml. It is also the name of the parameter
     */
    public ParameterDefinition(List<String> actuatorNames, String blueberryConfig) {
        this.actuatorNames = List.copyOf(actuatorNames);
        this.blueberryConfig = blueberryConfig;
    }

    /**
     * @return the name of the parameter: the key used to get it (getParameter, getParameterValue)
     */
    public String name() {
        return blueberryConfig;
    }

    public List<String> actuatorNames() {
        return actuatorNames;
    }

    public String blueberryConfig() {
        return blueberryConfig;
    }

    /**
     * Where the value of this parameter comes from, to give as the command of a verification of a rule
     *
     * @param fromActuator true if the component gave the value, false if it is the configuration of Blueberry
     * @return "actuator:CAMUNDA_OPTIMIZE_BACKUP_REPOSITORY_NAME" (the first name of the actuator), or "config:optimizeRepository" (the key of the configuration)
     */
    public String origin(boolean fromActuator) {
        if (fromActuator && !actuatorNames.isEmpty()) {
            return "actuator:" + actuatorNames.get(0);
        }
        return "config:" + blueberryConfig;
    }

    @Override
    public String toString() {
        return blueberryConfig;
    }
}
