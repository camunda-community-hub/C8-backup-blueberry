package io.camunda.blueberry.connect.container;

import com.google.cloud.storage.Blob;
import com.google.cloud.storage.BlobId;
import com.google.cloud.storage.BlobInfo;
import com.google.cloud.storage.Storage;
import com.google.cloud.storage.StorageOptions;
import io.camunda.blueberry.platform.componentconfig.OrchestrationParameter;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

@Component
public class ContainerGCS implements Container {

    public static final String GCS = "gcs";
    private final OrchestrationParameter orchestrationParameter;
    // the service account key file. Empty: the application default credentials
    @org.springframework.beans.factory.annotation.Value("${blueberry.orchestrationConfig.container.gcs.credentialsFile:}")
    private String credentialsFile;
    // the content of the service account key (the JSON itself). Empty: use the file, or the application default credentials
    @org.springframework.beans.factory.annotation.Value("${blueberry.orchestrationConfig.container.gcs.credentials:}")
    private String credentials;

    // To read the key when it is written as a YAML structure (type, project_id, private_key...) and not as a text
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.core.env.Environment environment;

    public ContainerGCS(OrchestrationParameter orchestrationParameter) {
        this.orchestrationParameter = orchestrationParameter;
    }

    @Override
    public String getType() {
        return GCS;
    }

    @Override
    public String getElasticsearchPayload(String basePathInsideContainer) {
        String bucket = orchestrationParameter.getParameterString(OrchestrationParameter.GCS_BUCKETNAME);

        return String.format("""
                {
                  "type": "%s",
                  "settings": {
                    "bucket": "%s",
                    "base_path": "%s",
                    "client": "default"
                  }
                }
                """, GCS, bucket, basePathInsideContainer);
    }

    @Override
    public String getInformation() {
        String bucket = orchestrationParameter.getParameterString(OrchestrationParameter.GCS_BUCKETNAME);
        return "Container type[" + GCS + "] bucket[" + bucket + "]";
    }

    /**
     * The credentials, in this order: the key itself (container.gcs.credentials), the key file blueberry.orchestrationConfig.container.gcs.credentialsFile if set, else the application default credentials of Google
     * (GOOGLE_APPLICATION_CREDENTIALS, the service account of the machine). Without any, Google sees an anonymous caller.
     */
    /**
     * The key as a JSON text: the parameter credentials when it is a text, else the JSON built from the YAML structure written under credentials.
     * Null when there is none
     */
    String credentialsJson() {
        if (credentials != null && !credentials.isBlank()) {
            return credentials.trim();
        }
        if (environment == null) {
            return null;
        }
        try {
            java.util.Map<String, Object> structure = org.springframework.boot.context.properties.bind.Binder.get(environment)
                    .bind("blueberry.orchestration-config.container.gcs.credentials",
                            org.springframework.boot.context.properties.bind.Bindable.mapOf(String.class, Object.class))
                    .orElse(null);
            if (structure == null || structure.isEmpty()) {
                return null;
            }
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(structure);
        } catch (Exception e) {
            throw new IllegalStateException("blueberry.orchestrationConfig.container.gcs.credentials is not a valid service account key: " + e.getMessage(), e);
        }
    }

    private Storage client() {
        String json = credentialsJson();
        if (json != null) {
            try (java.io.InputStream stream = new java.io.ByteArrayInputStream(json.getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
                return StorageOptions.newBuilder().setCredentials(com.google.auth.oauth2.GoogleCredentials.fromStream(stream)).build().getService();
            } catch (IOException e) {
                throw new IllegalStateException("blueberry.orchestrationConfig.container.gcs.credentials is not a valid service account key: " + e.getMessage(), e);
            }
        }
        String file = credentialsFile;
        if (file != null && !file.isBlank()) {
            try (java.io.InputStream stream = java.nio.file.Files.newInputStream(java.nio.file.Path.of(file.trim()))) {
                return StorageOptions.newBuilder().setCredentials(com.google.auth.oauth2.GoogleCredentials.fromStream(stream)).build().getService();
            } catch (IOException e) {
                throw new IllegalStateException("Can't read the credentials file [" + file + "] (blueberry.orchestrationConfig.container.gcs.credentialsFile): " + e.getMessage(), e);
            }
        }
        return StorageOptions.getDefaultInstance().getService();
    }

    private String bucket() {
        String bucket = orchestrationParameter.getParameterString(OrchestrationParameter.GCS_BUCKETNAME);
        if (bucket == null || bucket.isBlank()) {
            throw new IllegalStateException("blueberry.orchestrationConfig.container.gcs.bucketName is not set");
        }
        return bucket.trim();
    }

    private static String prefix(String folderName) {
        String folder = Container.cleanFolder(folderName);
        return folder.isEmpty() ? "" : folder + "/";
    }

    private static IOException io(String action, Exception e) {
        return new IOException("GCS " + action + " failed: " + e.getMessage(), e);
    }

    @Override
    public void copyTo(File sourceFile, String folderName, String fileName) throws IOException {
        String key = Container.key(folderName, fileName);
        try {
            client().createFrom(BlobInfo.newBuilder(BlobId.of(bucket(), key)).build(), sourceFile.toPath());
        } catch (RuntimeException e) {
            throw io("upload of " + key, e);
        }
    }

    @Override
    public void copyFrom(String folderName, String fileName, File targetFile) throws IOException {
        String key = Container.key(folderName, fileName);
        Blob blob;
        try {
            blob = client().get(BlobId.of(bucket(), key));
            if (blob != null) {
                Files.deleteIfExists(targetFile.toPath());
                blob.downloadTo(targetFile.toPath());
            }
        } catch (RuntimeException e) {
            throw io("download of " + key, e);
        }
        if (blob == null) {
            throw new IOException("File " + key + " does not exist in the bucket");
        }
    }

    @Override
    public List<ContainerFile> getListBackup(String folderName) throws IOException {
        List<ContainerFile> list = new ArrayList<>();
        String prefix = prefix(folderName);
        try {
            for (Blob blob : client().list(bucket(), Storage.BlobListOption.prefix(prefix), Storage.BlobListOption.currentDirectory()).iterateAll()) {
                if (blob.isDirectory()) {
                    continue;
                }
                String name = blob.getName().substring(prefix.length());
                if (!name.isEmpty() && !name.equals(FOLDER_MARKER)) {
                    list.add(new ContainerFile(name, blob.getUpdateTimeOffsetDateTime() == null ? null : blob.getUpdateTimeOffsetDateTime().toInstant(),
                            blob.getSize() == null ? -1 : blob.getSize()));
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
            return client().delete(BlobId.of(bucket(), key));
        } catch (RuntimeException e) {
            throw io("delete of " + key, e);
        }
    }

    @Override
    public boolean folderExists(String folderName) throws IOException {
        String prefix = prefix(folderName);
        try {
            return client().list(bucket(), Storage.BlobListOption.prefix(prefix), Storage.BlobListOption.pageSize(1)).getValues().iterator().hasNext();
        } catch (RuntimeException e) {
            throw io("check of " + prefix, e);
        }
    }

    @Override
    public void createFolder(String folderName) throws IOException {
        String key = Container.key(folderName, FOLDER_MARKER);
        try {
            client().create(BlobInfo.newBuilder(BlobId.of(bucket(), key)).build(), new byte[0]);
        } catch (RuntimeException e) {
            throw io("creation of " + key, e);
        }
    }
}
