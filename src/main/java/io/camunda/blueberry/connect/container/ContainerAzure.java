package io.camunda.blueberry.connect.container;

import com.azure.storage.blob.BlobContainerClient;
import com.azure.storage.blob.BlobContainerClientBuilder;
import com.azure.storage.blob.models.BlobItem;
import com.azure.storage.blob.models.ListBlobsOptions;
import io.camunda.blueberry.platform.componentconfig.OrchestrationParameter;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Component
public class ContainerAzure implements Container {

    public static final String AZURE = "azure";
    OrchestrationParameter orchestrationParameter;

    ContainerAzure(OrchestrationParameter orchestrationParameter) {
        this.orchestrationParameter = orchestrationParameter;
    }

    private static String prefix(String folderName) {
        String folder = Container.cleanFolder(folderName);
        return folder.isEmpty() ? "" : folder + "/";
    }

    private static IOException io(String action, Exception e) {
        return new IOException("Azure " + action + " failed: " + e.getMessage(), e);
    }

    @Override
    public String getType() {
        return AZURE;
    }

    @Override
    public String getElasticsearchPayload(String basePathInsideContainer) {
        String containerName = orchestrationParameter.getParameterString(OrchestrationParameter.AZURE_CONTAINERNAME);
        return String.format("""
                {
                  "type": "%s",
                  "settings": {
                    "container": "%s",
                    "base_path": "%s"
                  }
                }
                """, AZURE, containerName, basePathInsideContainer);

    }

    public String getLocation() {
        return orchestrationParameter.getParameterString(OrchestrationParameter.AZURE_CONTAINERNAME);
    }

    public String getInformation() {
        String containerName = orchestrationParameter.getParameterString(OrchestrationParameter.AZURE_CONTAINERNAME);
        return "Container type[" + AZURE + "] name[" + containerName + "]";
    }

    /**
     * The connection string: blueberry.orchestrationConfig.container.azure.connectionString, else the environment variable of the Zeebe broker
     */
    private BlobContainerClient client() {
        String connectionString = orchestrationParameter.getParameterString("container.azure.connectionString");
        if (connectionString == null || connectionString.isBlank()) {
            connectionString = System.getenv(OrchestrationParameter.AZURE_CONNECTIONSTRING);
        }
        String containerName = orchestrationParameter.getParameterString(OrchestrationParameter.AZURE_CONTAINERNAME);
        if (connectionString == null || connectionString.isBlank()) {
            throw new IllegalStateException("blueberry.orchestrationConfig.container.azure.connectionString is not set");
        }
        if (containerName == null || containerName.isBlank()) {
            throw new IllegalStateException("blueberry.orchestrationConfig.container.azure.containerName is not set");
        }
        return new BlobContainerClientBuilder().connectionString(connectionString.trim()).containerName(containerName.trim()).buildClient();
    }

    @Override
    public void copyTo(File sourceFile, String folderName, String fileName) throws IOException {
        String key = Container.key(folderName, fileName);
        try {
            client().getBlobClient(key).uploadFromFile(sourceFile.getAbsolutePath(), true);
        } catch (RuntimeException e) {
            throw io("upload of " + key, e);
        }
    }

    @Override
    public void copyFrom(String folderName, String fileName, File targetFile) throws IOException {
        String key = Container.key(folderName, fileName);
        try {
            client().getBlobClient(key).downloadToFile(targetFile.getAbsolutePath(), true);
        } catch (RuntimeException e) {
            throw io("download of " + key, e);
        }
    }

    @Override
    public List<ContainerFile> getListBackup(String folderName) throws IOException {
        List<ContainerFile> list = new ArrayList<>();
        String prefix = prefix(folderName);
        try {
            for (BlobItem item : client().listBlobsByHierarchy("/", new ListBlobsOptions().setPrefix(prefix), null)) {
                if (Boolean.TRUE.equals(item.isPrefix())) {
                    continue;
                }
                String name = item.getName().substring(prefix.length());
                if (!name.isEmpty() && !name.equals(FOLDER_MARKER)) {
                    Instant modified = item.getProperties() == null || item.getProperties().getLastModified() == null ? null
                            : item.getProperties().getLastModified().toInstant();
                    long size = item.getProperties() == null || item.getProperties().getContentLength() == null ? -1 : item.getProperties().getContentLength();
                    list.add(new ContainerFile(name, modified, size));
                }
            }
        } catch (RuntimeException e) {
            throw io("list of " + prefix, e);
        }
        return list;
    }

    @Override
    public boolean delete(String folderName, String fileName) throws IOException {
        String key = Container.key(folderName, fileName);
        try {
            return client().getBlobClient(key).deleteIfExists();
        } catch (RuntimeException e) {
            throw io("delete of " + key, e);
        }
    }

    @Override
    public boolean folderExists(String folderName) throws IOException {
        String prefix = prefix(folderName);
        try {
            return client().listBlobsByHierarchy("/", new ListBlobsOptions().setPrefix(prefix).setMaxResultsPerPage(1), null).iterator().hasNext();
        } catch (RuntimeException e) {
            throw io("check of " + prefix, e);
        }
    }

    @Override
    public void createFolder(String folderName) throws IOException {
        String key = Container.key(folderName, FOLDER_MARKER);
        try {
            client().getBlobClient(key).upload(new ByteArrayInputStream(new byte[0]), 0, true);
        } catch (RuntimeException e) {
            throw io("creation of " + key, e);
        }
    }
}
