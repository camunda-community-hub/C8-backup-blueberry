package io.camunda.blueberry.platform.componentconfig;

import io.camunda.blueberry.connect.BackupComponentInt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The values of the parameters of any component (the orchestration cluster, Optimize): read in the actuator of the component, else in the
 * configuration of Blueberry. This class knows nothing of a component: the definitions are in {@link OrchestrationParameter} and
 * {@link OptimizeParameter}, which load their values here.
 * <p>
 * Everything loaded is kept, by component then by definition: the values are asked again only when a component asks for a new load.
 */
@Component
public class ParameterFactory {
    private final Logger logger = LoggerFactory.getLogger(ParameterFactory.class);
    private final AccessActuator accessActuator;
    private final Environment springEnvironment;

    /**
     * What was loaded: for each component, its parameters (the value, and where it comes from). A load replaces the parameters of its component
     */
    private final Map<BackupComponentInt.COMPONENT, Map<ParameterDefinition, Parameter>> cache = new ConcurrentHashMap<>();

    /**
     * What the last load of each component gave
     */
    private final Map<BackupComponentInt.COMPONENT, LoadResult> lastLoads = new ConcurrentHashMap<>();

    public ParameterFactory(AccessActuator accessActuator, Environment springEnvironment) {
        this.accessActuator = accessActuator;
        this.springEnvironment = springEnvironment;
    }

    /**
     * What a load gave
     *
     * @param reachable  /actuator/env of the component answered
     * @param masked     the component answered, but hides at least one value (******)
     * @param note       why something is missing: not exposed, hidden, not defined. Empty if everything was found
     * @param parameters the parameters loaded
     */
    public record LoadResult(boolean reachable, boolean masked, String note, Map<ParameterDefinition, Parameter> parameters) {
    }

    /**
     * Load the parameters of a component: the value of the actuator (GET /actuator/env of the component), or, when the actuator can't be
     * reached or does not give it, the one of the configuration of Blueberry. All the parameters are kept in the cache of the component.
     *
     * @param component    the component
     * @param definitions  the parameters to load
     * @param actuatorUrl  the url of /actuator/env of the component
     * @param configPrefix where the fallback values are in the configuration of Blueberry: the prefix of the key of each definition
     *                     (blueberry.orchestrationConfig. for the orchestration cluster, blueberry. for Optimize)
     */
    public LoadResult loadParameterViaActuator(BackupComponentInt.COMPONENT component, List<ParameterDefinition> definitions,
                                               String actuatorUrl, String configPrefix) {
        Map<String, List<String>> wanted = new LinkedHashMap<>();
        for (ParameterDefinition definition : definitions) {
            wanted.put(definition.name(), definition.actuatorNames());
        }
        logger.info("Access actuator component [{}] via URL[{}]", component, actuatorUrl);
        AccessActuator.Result environment = accessActuator.readEnvironment(actuatorUrl, wanted);

        Map<ParameterDefinition, Parameter> loaded = new LinkedHashMap<>();
        for (ParameterDefinition definition : definitions) {
            String name = definition.name();
            String fromActuator = environment.values().get(name);
            if (fromActuator != null) {
                loaded.put(definition, new Parameter(definition, fromActuator, Parameter.Origin.ACTUATOR));
            } else {
                String property = springEnvironment.getProperty(configPrefix + definition.blueberryConfig());
                String fromConfig = property == null ? "" : property.trim();
                loaded.put(definition, new Parameter(definition, fromConfig.isEmpty() ? null : fromConfig, Parameter.Origin.CONFIG));
            }
        }
        cache.put(component, loaded);
        logger.info("Parameters of [{}] loaded: actuator reachable={}, {} of {} read in the actuator",
                component, environment.reachable(), environment.values().size(), loaded.size());
        LoadResult result = new LoadResult(environment.reachable(), environment.masked(), environment.note(), loaded);
        lastLoads.put(component, result);
        return result;
    }

    /**
     * @return true if a load was done for this component: its parameters are in the cache
     */
    public boolean isLoaded(BackupComponentInt.COMPONENT component) {
        return cache.containsKey(component);
    }

    /**
     * @return what the last load of the component gave (the actuator reachable or not...), null if the component was never loaded
     */
    public LoadResult getLoadResult(BackupComponentInt.COMPONENT component) {
        return lastLoads.get(component);
    }

    /* ******************************************************************** */
    /*  The values loaded                                                   */
    /* ******************************************************************** */

    /**
     * @return the parameter (value and origin) loaded for this component, null if it was not loaded
     */
    public Parameter getParameter(BackupComponentInt.COMPONENT component, ParameterDefinition definition) {
        Map<ParameterDefinition, Parameter> parameters = cache.get(component);
        return parameters == null ? null : parameters.get(definition);
    }

    /**
     * @return the parameter (value and origin) of this component, null if no parameter loaded for it has this name
     */
    public Parameter getParameter(BackupComponentInt.COMPONENT component, String parameterName) {
        Map<ParameterDefinition, Parameter> parameters = cache.get(component);
        if (parameters == null) {
            return null;
        }
        for (Map.Entry<ParameterDefinition, Parameter> entry : parameters.entrySet()) {
            if (entry.getKey().name().equals(parameterName)) {
                return entry.getValue();
            }
        }
        return null;
    }

    public Object getParameterValue(BackupComponentInt.COMPONENT component, ParameterDefinition definition) {
        Parameter parameter = getParameter(component, definition);
        return parameter == null ? null : parameter.getValue();
    }

    /**
     * @return the value of the parameter, null if it is unknown or has no value
     */
    public Object getParameterValue(BackupComponentInt.COMPONENT component, String parameterName) {
        Parameter parameter = getParameter(component, parameterName);
        return parameter == null ? null : parameter.getValue();
    }

    public String getParameterString(BackupComponentInt.COMPONENT component, ParameterDefinition definition) {
        Object value = getParameterValue(component, definition);
        return value == null ? "" : String.valueOf(value).trim();
    }

    /**
     * @return the value of the parameter as a text, trimmed, empty if there is none
     */
    public String getParameterString(BackupComponentInt.COMPONENT component, String parameterName) {
        Object value = getParameterValue(component, parameterName);
        return value == null ? "" : String.valueOf(value).trim();
    }

    /**
     * @return the parameters loaded for a component
     */
    public List<Parameter> getParameters(BackupComponentInt.COMPONENT component) {
        Map<ParameterDefinition, Parameter> parameters = cache.get(component);
        return parameters == null ? List.of() : List.copyOf(parameters.values());
    }

    /**
     * @return all the parameters loaded, whatever the component
     */
    public List<Parameter> getParameters() {
        List<Parameter> all = new ArrayList<>();
        for (Map<ParameterDefinition, Parameter> parameters : cache.values()) {
            all.addAll(parameters.values());
        }
        return all;
    }

    /**
     * The normalized answer of the rules: the values of a component by name, and how they were read
     */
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
