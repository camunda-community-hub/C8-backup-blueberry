package io.camunda.blueberry.connect.secondary;

import io.camunda.blueberry.connect.container.Container;
import io.camunda.blueberry.connect.container.ContainerFactory;
import io.camunda.blueberry.platform.componentconfig.OrchestrationParameter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * The container (S3, Azure, GCS, filesystem) where the files of the backups of a database are kept: the dump of PostgreSQL, the backup
 * of SQL Server. Its type is given by the configuration of Blueberry (blueberry.orchestrationConfig.container.containerType), else by the cluster.
 * The folder inside the container is given by each storage (secondarystorage.postgres.storageDirectoryInContainer, secondarystorage.sqlserver.storageDirectory).
 */
@Component
public class SecondaryStorageContainer {

    private final OrchestrationParameter orchestrationParameter;
    private final ContainerFactory containerFactory;

    @Autowired
    public SecondaryStorageContainer(OrchestrationParameter orchestrationParameter, ContainerFactory containerFactory) {
        this.orchestrationParameter = orchestrationParameter;
        this.containerFactory = containerFactory;
    }

    /**
     * The key of the configuration of Blueberry which gives the container of the files of a database
     */
    public static final String CONFIG_KEY = "blueberry.orchestrationConfig." + OrchestrationParameter.CONTAINER_CONTAINERTYPE.blueberryConfig();

    @Autowired(required = false)
    private Environment environment;

    /**
     * The type of the container: the configuration of Blueberry first (the cluster may keep its own backups in a filesystem while the dumps
     * of the database go to a bucket), else the one of the cluster
     */
    public String getContainerType() {
        String configured = configuredType();
        if (!configured.isEmpty()) {
            return configured;
        }
        String type = orchestrationParameter == null ? null : orchestrationParameter.getParameterString(OrchestrationParameter.CONTAINER_CONTAINERTYPE);
        return type == null ? "" : type;
    }

    /**
     * @return true if the type of the container is the one of the configuration of Blueberry
     */
    public boolean isFromConfig() {
        return !configuredType().isEmpty();
    }

    private String configuredType() {
        String value = environment == null ? null : environment.getProperty(CONFIG_KEY);
        return value == null ? "" : value.trim();
    }

    /**
     * @return null if the container is unknown
     */
    public Container find() {
        return containerFactory == null ? null : containerFactory.getContainerFromType(getContainerType());
    }

    /**
     * @return the container, never null
     * @throws IOException the container type is not set, not known, or not completely configured
     */
    public Container get() throws IOException {
        Container container = find();
        if (container == null) {
            throw new IOException("The container [" + getContainerType() + "] of the cluster is unknown (container.containerType): the files of the backup can't be stored");
        }
        String problem = container.getConfigurationProblem();
        if (problem != null) {
            throw new IOException("The container [" + container.getType() + "] is not configured: " + problem);
        }
        return container;
    }
}
