package io.camunda.blueberry.connect.container;

import io.camunda.blueberry.platform.componentconfig.OrchestrationParameter;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * A directory (a Docker volume, a mounted share) shared by Elasticsearch and Zeebe. The repository is of the type "fs":
 * <pre>
 * PUT /_snapshot/{repository}
 * {"type": "fs", "settings": {"location": "/usr/share/elasticsearch/backups/elasticsearch"}}
 * </pre>
 * The location is {@code blueberry.orchestrationConfig.container.filesystem.path}, as Elasticsearch sees it.
 * <p>
 * Elasticsearch accepts the location only if it is inside one of its {@code path.repo} directories
 * (elasticsearch.yml, or the environment variable {@code path.repo=/usr/share/elasticsearch/backups} in Docker), and if the
 * directory exists and is writable by the elasticsearch user.
 * <p>
 * The base path of the component (zeeberecord, optimize) is not used: the repository points to the directory as it is,
 * so use one repository for all the snapshots (as the documentation of Camunda 8.8 and over does).
 */
@Component
public class ContainerFilesystem implements Container {

    public static final String FILESYSTEM = "filesystem";
    private final OrchestrationParameter orchestrationParameter;

    public ContainerFilesystem(OrchestrationParameter orchestrationParameter) {
        this.orchestrationParameter = orchestrationParameter;
    }

    /**
     * The path is written in a JSON string
     */
    static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    @Override
    public String getType() {
        return FILESYSTEM;
    }

    @Override
    public String getElasticsearchPayload(String basePathInsideContainer) {
        return String.format("""
                {
                  "type": "fs",
                  "settings": {
                    "location": "%s"
                  }
                }
                """, escape(orchestrationParameter.getParameterString(OrchestrationParameter.FILESYSTEM_PATH)));
    }

    @Override
    public String getLocation() {
        return orchestrationParameter.getParameterString(OrchestrationParameter.FILESYSTEM_PATH);
    }

    @Override
    public String getInformation() {
        String path = orchestrationParameter.getParameterString(OrchestrationParameter.FILESYSTEM_PATH);
        return "Container type[" + FILESYSTEM + "] location[" + path + "]"
                + (path.isEmpty() ? ": blueberry.orchestrationConfig.container.filesystem.path is not set" : "")
                + ". Elasticsearch needs path.repo to contain this location, and the directory must be writable by Elasticsearch";
    }

    @Override
    public String getConfigurationProblem() {
        return orchestrationParameter.getParameterString(OrchestrationParameter.FILESYSTEM_PATH).isEmpty()
                ? "blueberry.orchestrationConfig.container.filesystem.path is not set: it is the directory of the repository, as Elasticsearch sees it "
                + "(for example /usr/share/elasticsearch/backups/elasticsearch)"
                : null;
    }


    /**
     * The directory of the container, as Blueberry sees it (the same path as Elasticsearch: a shared volume mounted at the same place)
     */
    private Path folder(String folderName) {
        String root = orchestrationParameter.getParameterString(OrchestrationParameter.FILESYSTEM_PATH);
        if (root == null || root.isBlank()) {
            throw new IllegalStateException(getConfigurationProblem());
        }
        String clean = Container.cleanFolder(folderName);
        return clean.isEmpty() ? Path.of(root) : Path.of(root, clean);
    }

    @Override
    public void copyTo(File sourceFile, String folderName, String fileName) throws IOException {
        Path target = folder(folderName).resolve(fileName);
        Container.key(folderName, fileName);
        Files.createDirectories(target.getParent());
        // written under another name, then renamed: a file is in the list only when complete
        Path partial = target.resolveSibling(fileName + ".part");
        Files.copy(sourceFile.toPath(), partial, StandardCopyOption.REPLACE_EXISTING);
        Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING);
    }

    @Override
    public void copyFrom(String folderName, String fileName, File targetFile) throws IOException {
        Container.key(folderName, fileName);
        Path source = folder(folderName).resolve(fileName);
        if (!Files.isRegularFile(source)) {
            throw new IOException("File " + source + " does not exist in the container");
        }
        Files.copy(source, targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    @Override
    public List<ContainerFile> getListBackup(String folderName) throws IOException {
        List<ContainerFile> list = new ArrayList<>();
        Path directory = folder(folderName);
        if (!Files.isDirectory(directory)) {
            return list;
        }
        try (Stream<Path> files = Files.list(directory)) {
            for (Path file : files.toList()) {
                if (Files.isRegularFile(file) && !file.getFileName().toString().endsWith(".part")) {
                    list.add(new ContainerFile(file.getFileName().toString(), Files.getLastModifiedTime(file).toInstant(), Files.size(file)));
                }
            }
        }
        return list;
    }

    @Override
    public boolean delete(String folderName, String fileName) throws IOException {
        Container.key(folderName, fileName);
        return Files.deleteIfExists(folder(folderName).resolve(fileName));
    }

    @Override
    public boolean folderExists(String folderName) throws IOException {
        return Files.isDirectory(folder(folderName));
    }

    @Override
    public void createFolder(String folderName) throws IOException {
        Files.createDirectories(folder(folderName));
    }
}
