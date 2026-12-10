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

    /**
     * @return the variable of the cluster (CAMUNDA_DATA_...): the first name of the actuator written in upper case, else the first name. Empty if the
     * parameter does not exist in the cluster
     */
    public String envName() {
        return actuatorNames.stream().filter(n -> n.matches("[A-Z0-9_]+")).findFirst().orElse(actuatorNames.isEmpty() ? "" : actuatorNames.get(0));
    }

    /**
     * @return the property of the cluster (camunda.data....): the first name of the actuator which has a dot. Empty if none
     */
    public String propertyName() {
        return actuatorNames.stream().filter(n -> n.contains(".")).findFirst().orElse("");
    }

    public String blueberryConfig() {
        return blueberryConfig;
    }

    @Override
    public String toString() {
        return blueberryConfig;
    }
}
