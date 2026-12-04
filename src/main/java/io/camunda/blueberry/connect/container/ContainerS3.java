package io.camunda.blueberry.connect.container;

import io.camunda.blueberry.platform.componentconfig.OrchestrationParameter;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.core.sync.ResponseTransformer;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

@Component
public class ContainerS3 implements Container {

    public static final String S3 = "s3";
    private final OrchestrationParameter orchestrationParameter;

    public ContainerS3(OrchestrationParameter orchestrationParameter) {
        this.orchestrationParameter = orchestrationParameter;
    }

    @Override
    public String getType() {
        return S3;
    }

    @Override
    public String getElasticsearchPayload(String basePathInsideContainer) {
        String bucket = orchestrationParameter.getParameterString(OrchestrationParameter.S3_BUCKETNAME);
        String region = orchestrationParameter.getParameterString(OrchestrationParameter.S3_REGION);
        return String.format("""
                {
                  "type": "%s",
                  "settings": {
                    "bucket": "%s",
                    "base_path": "%s",
                    "region": "%s"
                  }
                }
                """, S3, bucket, basePathInsideContainer, region);
    }

    @Override
    public String getInformation() {
        String bucket = orchestrationParameter.getParameterString(OrchestrationParameter.S3_BUCKETNAME);
        String region = orchestrationParameter.getParameterString(OrchestrationParameter.S3_REGION);
        return "Container type[" + S3 + "] bucket[" + bucket + "] region[" + region + "]";
    }

    /**
     * The credentials are the default provider chain of AWS (environment, profile, role of the machine)
     */
    private S3Client client() {
        String region = orchestrationParameter.getParameterString(OrchestrationParameter.S3_REGION);
        var builder = S3Client.builder();
        if (region != null && !region.isBlank()) {
            builder.region(Region.of(region.trim()));
        }
        return builder.build();
    }

    private String bucket() {
        String bucket = orchestrationParameter.getParameterString(OrchestrationParameter.S3_BUCKETNAME);
        if (bucket == null || bucket.isBlank()) {
            throw new IllegalStateException("blueberry.orchestrationConfig.container.s3.bucketName is not set");
        }
        return bucket.trim();
    }

    private static String prefix(String folderName) {
        String folder = Container.cleanFolder(folderName);
        return folder.isEmpty() ? "" : folder + "/";
    }

    private static IOException io(String action, Exception e) {
        return new IOException("S3 " + action + " failed: " + e.getMessage(), e);
    }

    @Override
    public void copyTo(File sourceFile, String folderName, String fileName) throws IOException {
        String key = Container.key(folderName, fileName);
        try (S3Client s3 = client()) {
            s3.putObject(PutObjectRequest.builder().bucket(bucket()).key(key).build(), RequestBody.fromFile(sourceFile));
        } catch (RuntimeException e) {
            throw io("upload of " + key, e);
        }
    }

    @Override
    public void copyFrom(String folderName, String fileName, File targetFile) throws IOException {
        String key = Container.key(folderName, fileName);
        Files.deleteIfExists(targetFile.toPath());
        try (S3Client s3 = client()) {
            s3.getObject(GetObjectRequest.builder().bucket(bucket()).key(key).build(), ResponseTransformer.toFile(targetFile.toPath()));
        } catch (RuntimeException e) {
            throw io("download of " + key, e);
        }
    }

    @Override
    public List<ContainerFile> getListBackup(String folderName) throws IOException {
        List<ContainerFile> list = new ArrayList<>();
        String prefix = prefix(folderName);
        try (S3Client s3 = client()) {
            for (S3Object object : s3.listObjectsV2Paginator(ListObjectsV2Request.builder().bucket(bucket()).prefix(prefix).delimiter("/").build()).contents()) {
                String name = object.key().substring(prefix.length());
                if (!name.isEmpty() && !name.equals(FOLDER_MARKER)) {
                    list.add(new ContainerFile(name, object.lastModified(), object.size()));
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
        try (S3Client s3 = client()) {
            try {
                s3.headObject(HeadObjectRequest.builder().bucket(bucket()).key(key).build());
            } catch (NoSuchKeyException e) {
                return false;
            }
            s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket()).key(key).build());
            return true;
        } catch (RuntimeException e) {
            throw io("delete of " + key, e);
        }
    }

    @Override
    public boolean folderExists(String folderName) throws IOException {
        String prefix = prefix(folderName);
        try (S3Client s3 = client()) {
            return s3.listObjectsV2(ListObjectsV2Request.builder().bucket(bucket()).prefix(prefix).maxKeys(1).build()).keyCount() > 0;
        } catch (RuntimeException e) {
            throw io("check of " + prefix, e);
        }
    }

    @Override
    public void createFolder(String folderName) throws IOException {
        String key = Container.key(folderName, FOLDER_MARKER);
        try (S3Client s3 = client()) {
            s3.putObject(PutObjectRequest.builder().bucket(bucket()).key(key).build(), RequestBody.empty());
        } catch (RuntimeException e) {
            throw io("creation of " + key, e);
        }
    }
}
