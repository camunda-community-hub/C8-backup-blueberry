package io.camunda.blueberry.connect.secondary;

import io.camunda.blueberry.connect.container.Container;
import io.camunda.blueberry.connect.container.ContainerFactory;
import io.camunda.blueberry.platform.componentconfig.OrchestrationParameter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * The container (S3, Azure, GCS, filesystem) where the files of the backups of a database are kept: the dump of PostgreSQL, the backup
 * of SQL Server. It is the container of the cluster (the parameter container.containerType), the one Elasticsearch writes its snapshots in.
 * The folder inside the container is given by each storage (secondarystorage.postgres.storageDirectory).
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

    public String getContainerType() {
        String type = orchestrationParameter == null ? null : orchestrationParameter.getParameterString(OrchestrationParameter.CONTAINER_CONTAINERTYPE);
        return type == null ? "" : type;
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
