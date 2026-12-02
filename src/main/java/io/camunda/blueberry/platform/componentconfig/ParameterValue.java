package io.camunda.blueberry.platform.componentconfig;

import io.camunda.blueberry.config.BlueberryConfig;
import io.camunda.blueberry.connect.BackupComponentInt;
import io.camunda.blueberry.exception.CommunicationException;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.*;

import static io.camunda.blueberry.platform.componentconfig.OrchestrationParameter.*;

/**
 * The values of the parameters: read in the actuator of the component, else in the configuration of Blueberry.
 * The parameters of the orchestration cluster are defined in {@link OrchestrationParameter}, the ones of Optimize in {@link OptimizeParameter}.
 */
@Component
public class ParameterValue {
    private static final List<String> actuatorKeys = List.of("contexts",
            "Camunda",
            "beans",
            "zeebe.broker-io.camunda.application.commons.configuration.BrokerBasedConfiguration$BrokerBasedProperties",
            "data",
            "backup");



    private final BlueberryConfig blueberryConfig;
    private final AccessActuator accessActuator;

    private final Environment springEnvironment;
    Logger logger = LoggerFactory.getLogger(ParameterValue.class);
    /**
     * One entry for each parameter of ENVIRONMENT. Replaced as a whole by refresh()
     */
    private volatile Map<String, Parameter> parameterMap = Map.of();
    /**
     * The last answer of /actuator/env
     */
    private volatile AccessActuator.Result lastEnvironment = new AccessActuator.Result(false, false, Map.of(), "");

    public ParameterValue(BlueberryConfig blueberryConfig,
                          AccessActuator accessActuator,
                          Environment springEnvironment) {
        this.blueberryConfig = blueberryConfig;
        this.accessActuator = accessActuator;
        this.springEnvironment = springEnvironment;
    }

    /**
     * The values of the variables CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_* read in /actuator/env
     */
    static ResultParameter fullFillFromEnvironment(ResultParameter resultParameter,
                                                   Map<String, String> values) {
        String store = values.get(CONTAINER_CONTAINERTYPE.name());
        resultParameter.parameters.put(CONTAINER_CONTAINERTYPE.name(), store);
        if (STORE_FILESYSTEM.equalsIgnoreCase(store)) {
            putIfPresent(resultParameter, CONTAINER_BASEPATH, values.get("container.filesystem.basePath"));
        }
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

    private static void putIfPresent(ResultParameter resultParameter, String key, String value) {
        if (value != null && !value.isBlank()) {
            resultParameter.parameters.put(key, value);
        }
    }

    /**
     * Collect all the parameters in /actuator/env of Zeebe. The value of a parameter is the one of the actuator, or, when the
     * actuator can't be reached or does not give it, the one of blueberry.orchestrationConfig in the application.yaml.
     */
    @PostConstruct
    public void refresh() {
        AccessActuator.Result environment = accessActuator.readEnvironment(ENVIRONMENT);
        Map<String, Parameter> collected = new LinkedHashMap<>();
        for (ParameterDefinition definition : PARAMETERS) {
            String name = definition.name();
            String fromActuator = environment.values().get(name);
            String fromConfig = getConfiguredValue(definition);
            if (fromActuator != null) {
                collected.put(name, new Parameter(name, fromActuator, Parameter.Origin.ACTUATOR));
            } else {
                collected.put(name, new Parameter(name, fromConfig.isEmpty() ? null : fromConfig, Parameter.Origin.CONFIG));
            }
        }
        this.lastEnvironment = environment;
        this.parameterMap = collected;
        logger.info("Orchestration parameters collected: actuator reachable={}, {} of {} read in the actuator",
                environment.reachable(), environment.values().size(), collected.size());
    }


    /**
     * @return the parameter (value and origin), null if the name is unknown
     */
    public Parameter getParameter(String parameterName) {
        return parameterMap.get(parameterName);
    }

    public Parameter getParameter(ParameterDefinition definition) {
        return parameterMap.get(definition.name());
    }

    public Object getParameterValue(ParameterDefinition definition) {
        return getParameterValue(definition.name());
    }

    public String getParameterString(ParameterDefinition definition) {
        return getParameterString(definition.name());
    }

    /**
     * Where the value of the parameter comes from, to give as the command of a verification of a rule:
     * "actuator:CAMUNDA_DATA_SECONDARYSTORAGE_TYPE" (the variable of the cluster), or "config:secondaryStorage.type"
     * (the key of blueberry.orchestrationConfig)
     */
    public String getOriginValueParameter(ParameterDefinition definition) {
        Parameter parameter = getParameter(definition);
        return definition.origin(parameter != null && parameter.getOrigin() == Parameter.Origin.ACTUATOR);
    }

    /**
     * @return the value of the parameter, null if it is unknown or has no value
     */
    public Object getParameterValue(String parameterName) {
        Parameter parameter = parameterMap.get(parameterName);
        return parameter == null ? null : parameter.getValue();
    }

    /**
     * @return the value of the parameter as a text, trimmed, empty if there is none
     */
    public String getParameterString(String parameterName) {
        Object value = getParameterValue(parameterName);
        return value == null ? "" : String.valueOf(value).trim();
    }

    /**
     * @return the value in the configuration (blueberry.orchestrationConfig), whatever the actuator says. Empty if there is none.
     * Private: the applications use getParameter() or getParameterValue()
     */
    private String getConfiguredValue(ParameterDefinition definition) {
        String value = springEnvironment.getProperty(CONFIG_PREFIX + definition.blueberryConfig());
        return value == null ? "" : value.trim();
    }

    /**
     * @return all the parameters collected
     */
    public List<Parameter> getParameters() {
        return List.copyOf(parameterMap.values());
    }

    /**
     * The values of the parameters, by name
     *
     * @param origin only the parameters with this origin (null: all of them); a parameter without value is ignored
     */
    private Map<String, String> valuesOf(Parameter.Origin origin) {
        Map<String, String> values = new HashMap<>();
        for (Parameter parameter : parameterMap.values()) {
            if (parameter.getValue() != null && (origin == null || parameter.getOrigin() == origin)) {
                values.put(parameter.getName(), String.valueOf(parameter.getValue()));
            }
        }
        return values;
    }

    /**
     * Access the parameter via the actuator method (/actuator/env of a component), then via the Blueberry configuration
     *
     * @param component      component to access
     * @param definitions    the parameters searched: the names in the actuator, and the key in the configuration of Blueberry
     * @param actuatorUrl    url to access parameters
     */
    public ResultParameter loadParameterViaActuator(BackupComponentInt.COMPONENT component, List<ParameterDefinition> definitions, String actuatorUrl) throws CommunicationException {

        ResultParameter resultParameter = new ResultParameter();
        Map<String, Object> actuator;

        try {
            // every name the parameters can have in the environment of the component
            List<String> listParameterActuator = definitions.stream().flatMap(definition -> definition.actuatorNames().stream()).toList();
            logger.info("Access actuator component [{}] via URL[{}] : ", component, actuatorUrl);
            actuator = readSystemEnvironment(listParameterActuator, actuatorUrl);
        } catch (Exception e) {
            if (e instanceof org.springframework.web.client.HttpStatusCodeException httpError) {
                // Expected: 404/401/403 when /actuator/env is not exposed or protected, 503 when the component is stopped
                // (during a restore). The access is optional, the value comes from the Blueberry configuration.
                // No stack trace for that.
                logger.info("Can't access actuator component [{}] via URL[{}]: HTTP {}. The 'env' endpoint is not exposed, or the component is not running (optional): the Blueberry configuration is used.",
                        component, actuatorUrl, httpError.getStatusCode().value());
            } else {
                logger.info("Can't access actuator component [{}] via URL[{}] : ", component, actuatorUrl, e);
            }
            throw CommunicationException.getInstanceFromComponent(component, e);
        }
        // The /actuator/env of the component answered
        resultParameter.envReachable = true;
        // access configuration
        Map<String, Object> configuration = blueberryConfig.getAll();

        for (ParameterDefinition definition : definitions) {
            String parameter = definition.name();
            // the first name of the definition that the component defines
            String keyInActuator = definition.actuatorNames().stream().filter(actuator::containsKey).findFirst().orElse(null);
            if (keyInActuator != null) {
                Object value = actuator.get(keyInActuator);
                if (AccessActuator.MASKED_VALUE.equals(value)) {
                    // The component hides the values (management.endpoint.env.show-values): the value is not usable
                    resultParameter.masked = true;
                    resultParameter.parameters.put(parameter, configuration.get(parameter));
                } else {
                    resultParameter.parameters.put(parameter, value);
                    resultParameter.accessActuator = true;
                }
            } else {
                // The value of the blueberry configuration
                resultParameter.parameters.put(parameter, configuration.get(parameter));
            }

            logger.debug("Access actuator parameter [{}]=>Key [{}] value[{}] : ", parameter, keyInActuator, resultParameter.parameters.get(parameter));
        }
        return resultParameter;
    }

    /**
     * Read the variables of the systemEnvironment property source in the /actuator/env of a component
     */
    private Map<String, Object> readSystemEnvironment(List<String> listParameters, String actuatorUrl) {
        Map<String, Object> result = new HashMap<>();
        RestTemplate restTemplate = new RestTemplate();
        logger.info("Access actuator url [{}]", actuatorUrl);

        Map<String, Object> env = restTemplate.getForObject(actuatorUrl, Map.class);
        if (env == null)
            return result;
        for (String param : listParameters) {
            List<Map<String, Object>> propertySources = (List<Map<String, Object>>) env.get("propertySources");
            for (Map<String, Object> propertySource : propertySources) {
                if (propertySource.get("name").equals("systemEnvironment")) {
                    Map<String, Object> properties = (Map<String, Object>) propertySource.get("properties");
                    Map<String, Object> propertie = (Map<String, Object>) properties.get(param);
                    // The variable may not exist in the environment of the component
                    if (propertie != null) {
                        result.put(param, propertie.get("value"));
                    }
                }
            }
        }
        return result;
    }

    public ResultParameter accessParameters() {

        // The rule asks the state of the cluster now: the parameters are collected again
        refresh();
        AccessActuator.Result environment = lastEnvironment;

        // 1. The environment of Zeebe: the variables CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_* (/actuator/env)
        Map<String, String> fromActuator = valuesOf(Parameter.Origin.ACTUATOR);
        if (fromActuator.containsKey(CONTAINER_CONTAINERTYPE.name())) {
            ResultParameter fromEnvironment = new ResultParameter();
            fromEnvironment.accessActuator = true;
            fromEnvironment.envReachable = true;
            fromEnvironment.info = "Read in the environment of Zeebe (" + blueberryConfig.getZeebeActuatorUrl() + "/actuator/env)";
            return fullFillFromEnvironment(fromEnvironment, fromActuator);
        }

        // 2. The configuration properties of the broker, 3. the configuration of Blueberry
        ResultParameter resultParameter = new ResultParameter();
        resultParameter.envReachable = environment.reachable();
        resultParameter.masked = environment.masked();
        String environmentNote = environment.note().isEmpty()
                ? "The variable " + ENV_PREFIX + "STORE is not defined in the environment of Zeebe."
                : environment.note();
        Map<String, Object> actuator;
        String actuatorUrl = blueberryConfig.getZeebeActuatorUrl() + "/actuator/configprops";
        try {
            actuator = accessActuator.accessActuator(BackupComponentInt.COMPONENT.ZEEBE,
                    actuatorUrl);
            resultParameter.accessActuator = true;
            resultParameter = fullFillFromActuator(resultParameter, actuator);
            if (!resultParameter.accessActuator) {
                // configprops answers, but the broker properties are not where this version puts them
                resultParameter.info = environmentNote + " " + resultParameter.info + " The values of the Blueberry configuration are used.";
                resultParameter = fullFillFromConfiguration(resultParameter);
            }
            return resultParameter;
        } catch (Exception e) {
            logger.info("Can't access actuator ZEEBE via URL[{}] : ",
                    actuatorUrl, e);
            resultParameter.accessActuator = false;
            resultParameter.info = environmentNote + " Can't access actuator ZEEBE on " + actuatorUrl + " : " + e.getMessage()
                    + " The values of the Blueberry configuration are used.";
            resultParameter = fullFillFromConfiguration(resultParameter);
        }
        return resultParameter;
    }

    private ResultParameter fullFillFromActuator(ResultParameter resultParameter,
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
            logger.info("Can't extract properties from actuator, no values from {}",
                    String.join("/", actuatorKeys));
            resultParameter.info = "Can't extract properties from actuator, no values from " +
                    String.join("/", actuatorKeys);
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

    private ResultParameter fullFillFromConfiguration(ResultParameter resultParameter) {
        // the parameters collected: the actuator, then blueberry.orchestrationConfig
        Map<String, String> values = valuesOf(null);
        values.putIfAbsent(CONTAINER_CONTAINERTYPE.name(), "");
        return fullFillFromEnvironment(resultParameter, values);
    }

    public static class ResultParameter {
        /**
         * True when the value was read in the /env of the component
         */
        public boolean accessActuator;
        /**
         * True when /env of the component answered, even if the value was not found or hidden
         */
        public boolean envReachable;
        /**
         * True when /env answered, but the component hides the value (******). Set management.endpoint.env.show-values=ALWAYS
         */
        public boolean masked;
        public String info;
        public Map<String, Object> parameters = new HashMap<>();
    }
}

