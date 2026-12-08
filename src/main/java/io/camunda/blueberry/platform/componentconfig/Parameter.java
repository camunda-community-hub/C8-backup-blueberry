package io.camunda.blueberry.platform.componentconfig;

/**
 * A parameter of a component: its definition, its value, and where the value comes from
 */
public class Parameter {
    private final ParameterDefinition parameterDefinition;
    private final Object value;
    private final Origin origin;

    public Parameter(ParameterDefinition parameterDefinition, Object value, Origin origin) {
        this.parameterDefinition = parameterDefinition;
        this.value = value;
        this.origin = origin;
    }

    public ParameterDefinition getParameterDefinition() {
        return parameterDefinition;
    }

    public String getName() {
        return parameterDefinition.name();
    }

    /**
     * @return the value, null if neither the actuator nor the configuration gave it
     */
    public Object getValue() {
        return value;
    }

    /**
     * @return the value as a text, empty if neither the actuator nor the configuration gave it
     */
    public String getValueString() {
        return value == null ? "" : value.toString();
    }

    /**
     * @return the name of the parameter, and where its value comes from: "backupRepositoryName (config)". To explain a value to the user
     */
    public String describe() {
        return getName() + " (" + getOriginLabel() + ")";
    }

    public Origin getOrigin() {
        return origin;
    }

    /**
     * @return the origin in lower case ("actuator", "config"), to display it
     */
    public String getOriginLabel() {
        return origin.name().toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * Where the value comes from, to give as the command of a verification of a rule:
     * "actuator:CAMUNDA_OPTIMIZE_BACKUP_REPOSITORY_NAME" (the first name of the actuator), or "config:optimizeRepository" (the key of the configuration)
     */
    public String getOriginCommand() {
        if (origin == Origin.ACTUATOR && !parameterDefinition.actuatorNames().isEmpty()) {
            return "actuator:" + parameterDefinition.actuatorNames().get(0);
        }
        return "config:" + parameterDefinition.blueberryConfig();
    }

    public String getHumanInformation() {
        StringBuilder stringBuilder = new StringBuilder();
        stringBuilder.append("[").append(getValueString()).append("] source ");
        if (origin == Origin.ACTUATOR) {
            stringBuilder.append("actuator");
            if (!parameterDefinition.actuatorNames().isEmpty()) {
                stringBuilder.append("-(").append(parameterDefinition.actuatorNames().getFirst()).append(")");
            }
        } else {
            stringBuilder.append("config-(").append(parameterDefinition.blueberryConfig()).append(")");
        }
        return stringBuilder.toString();
    }

    /**
     * Where the value comes from
     */
    public enum Origin {
        /**
         * /actuator/env of the component
         */
        ACTUATOR,
        /**
         * The configuration of Blueberry (application.yaml): the actuator can't be reached, or it does not give the variable
         */
        CONFIG
    }
}
