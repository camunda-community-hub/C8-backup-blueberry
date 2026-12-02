package io.camunda.blueberry.platform;

import io.camunda.blueberry.platform.componentconfig.ParameterDefinition;

import io.camunda.blueberry.platform.componentconfig.OptimizeParameter;

import io.camunda.blueberry.config.BlueberryConfig;
import io.camunda.blueberry.connect.BackupComponentInt;
import io.camunda.blueberry.platform.componentconfig.Parameter;
import io.camunda.blueberry.platform.componentconfig.ParameterFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * The Elasticsearch repositories of the components: the value in the blueberry configuration, and the value read in the cluster.
 * <p>
 * The value in the cluster is read in the /actuator/env of the component. It is empty when the component does not expose
 * "env", does not answer, or hides the values (******): the "comment" gives the reason.
 */
@Component
public class RepositoryInformation {

    /**
     * The actuator is called at most every 30 seconds: the pages ask this list often
     */
    private static final long CACHE_MILLIS = 30_000;
    private final BlueberryConfig blueberryConfig;
    private final OptimizeParameter optimizeParameter;
    private List<Repository> cache;
    private long cacheTime = 0;
    public RepositoryInformation(BlueberryConfig blueberryConfig, OptimizeParameter optimizeParameter) {
        this.blueberryConfig = blueberryConfig;
        this.optimizeParameter = optimizeParameter;
    }

    public synchronized List<Repository> list() {
        if (cache != null && System.currentTimeMillis() - cacheTime < CACHE_MILLIS) {
            return cache;
        }
        List<Repository> repositories = new ArrayList<>();
        // Operate and Tasklist have no repository of their own since 8.8: their indices are in the history backup
        repositories.add(readInCluster("optimize", blueberryConfig.getOptimizeRepository(),
                BackupComponentInt.COMPONENT.OPTIMIZE, OptimizeParameter.OPTIMIZE_REPOSITORY,
                blueberryConfig.getOptimizeActuatorUrl()));
        // The repository of the Zeebe records is created by blueberry: no component declares it
        repositories.add(new Repository("zeeberecord", blueberryConfig.getZeebeRecordRepository(), "", ""));
        cache = repositories;
        cacheTime = System.currentTimeMillis();
        return repositories;
    }

    /**
     * Read the repository declared by the component. When it can't be read, the cluster value is empty and the comment gives the reason.
     */
    private Repository readInCluster(String name, String configuration, BackupComponentInt.COMPONENT component,
                                     ParameterDefinition parameter, String actuatorUrl) {
        if (actuatorUrl == null || actuatorUrl.isBlank()) {
            return new Repository(name, configuration, "", "The actuator url of the component is not defined");
        }
        try {
            optimizeParameter.refresh();
            Parameter value = optimizeParameter.getParameter(parameter);
            ParameterFactory.LoadResult load = optimizeParameter.getLoadResult();
            if (value.getOrigin() == Parameter.Origin.ACTUATOR && value.getValue() instanceof String repository) {
                return new Repository(name, configuration, repository, "");
            }
            if (load.masked()) {
                return new Repository(name, configuration, "",
                        "env is exposed, but the values are hidden (******): set management.endpoint.env.show-values to ALWAYS");
            }
            return new Repository(name, configuration, "", "The variable of the repository is not defined in the component");
        } catch (Exception e) {
            // The actuator does not answer, or does not expose env
            return new Repository(name, configuration, "", "env is not exposed");
        }
    }

    /**
     * @param name          component: optimize, zeeberecord
     * @param configuration repository in the blueberry configuration (used by the backup and the restore)
     * @param cluster       repository read in the cluster. Empty: the value can't be read, see the comment
     * @param comment       why the cluster value is empty. Empty when the cluster value is given
     */
    public record Repository(String name, String configuration, String cluster, String comment) {
    }
}

