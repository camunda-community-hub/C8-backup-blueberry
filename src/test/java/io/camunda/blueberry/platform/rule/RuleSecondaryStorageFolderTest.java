package io.camunda.blueberry.platform.rule;

import io.camunda.blueberry.config.BlueberryConfig;
import io.camunda.blueberry.connect.BackupConnectInt;
import io.camunda.blueberry.connect.BackupInfo;
import io.camunda.blueberry.connect.OperationResult;
import io.camunda.blueberry.connect.container.ContainerFactory;
import io.camunda.blueberry.connect.container.ContainerFilesystem;
import io.camunda.blueberry.connect.secondary.ElasticSearchConnect;
import io.camunda.blueberry.connect.secondary.SecondaryStorageContainer;
import io.camunda.blueberry.connect.secondary.SecondaryStorageFactory;
import io.camunda.blueberry.connect.secondary.SecondaryStorageInt;
import io.camunda.blueberry.exception.BackupException;
import io.camunda.blueberry.exception.OperationException;
import io.camunda.blueberry.operation.OperationLog;
import io.camunda.blueberry.platform.componentconfig.OrchestrationParameter;
import io.camunda.blueberry.platform.componentconfig.TestOrchestration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SecSto.10: the container contains the folder of the files of the backups (Configure creates it). SecSto.11: Blueberry can write in it.
 */
class RuleSecondaryStorageFolderTest {

    /**
     * A storage which keeps its files in the folder "postgres" of the container
     */
    private static class StorageWithFolder implements SecondaryStorageInt {
        public String getName() {
            return "ElasticSearch";
        }

        public boolean isActive() {
            return true;
        }

        public BackupConnectInt.COMPONENT getComponent() {
            return BackupConnectInt.COMPONENT.SECONDARYSTORAGE;
        }

        public BackupOperation backup(Long backupId, OperationLog operationLog) throws BackupException {
            return new BackupOperation();
        }

        public BackupOperation waitBackup(Long backupId, OperationLog operationLog) throws BackupException {
            return new BackupOperation();
        }

        public List<BackupInfo> getListBackups() throws OperationException {
            return List.of();
        }

        public String getUrlListBackup() {
            return "";
        }

        @Override
        public String getStorageDirectory() {
            return "postgres";
        }
    }

    private static class RepositoryExists extends ElasticSearchConnect {
        RepositoryExists() {
            super(new BlueberryConfig(), null, null, null);
        }

        @Override
        public OperationResult existRepository(String repositoryName) {
            OperationResult result = new OperationResult();
            result.resultBoolean = true;
            result.command = "GET /_snapshot/" + repositoryName;
            result.details = "";
            return result;
        }
    }

    private static final String ENV = "{\"propertySources\":[{\"name\":\"systemEnvironment\",\"properties\":{"
            + "\"CAMUNDA_DATA_SECONDARYSTORAGE_TYPE\":{\"value\":\"elasticsearch\"},"
            + "\"CAMUNDA_DATA_SECONDARYSTORAGE_ELASTICSEARCH_BACKUP_REPOSITORYNAME\":{\"value\":\"camunda\"}}}]}";

    private static Rule.RuleInfo run(Path containerRoot, boolean configure) throws ReflectiveOperationException {
        OrchestrationParameter parameters = TestOrchestration.build(Map.of("container.containerType", "filesystem",
                "container.filesystem.path", containerRoot.toString()), ENV);
        SecondaryStorageFactory factory = new SecondaryStorageFactory(List.of(new StorageWithFolder()), parameters);
        BlueberryConfig blueberryConfig = new BlueberryConfig();
        Field backup = BlueberryConfig.class.getDeclaredField("backupSecondaryStorage");
        backup.setAccessible(true);
        backup.set(blueberryConfig, true);

        ContainerFactory containerFactory = new ContainerFactory();
        Field containers = ContainerFactory.class.getDeclaredField("containers");
        containers.setAccessible(true);
        containers.set(containerFactory, List.of(new ContainerFilesystem(parameters)));

        RuleSecondaryStorage rule = new RuleSecondaryStorage(factory, parameters, new RepositoryExists(), blueberryConfig);
        Field container = RuleSecondaryStorage.class.getDeclaredField("secondaryStorageContainer");
        container.setAccessible(true);
        container.set(rule, new SecondaryStorageContainer(parameters, containerFactory));
        return configure ? rule.configure() : rule.check();
    }

    private static boolean has(Rule.RuleInfo info, String text, Rule.RuleStatus status) {
        return info.getListVerifications().stream().anyMatch(v -> v.action() != null && v.action().contains(text) && v.actionStatus() == status);
    }

    @Test
    void theCheckFailsWhenTheFolderIsMissingAndCreatesNothing(@TempDir Path root) throws Exception {
        Rule.RuleInfo info = run(root, false);

        assertEquals(Rule.RuleStatus.FAILED, info.getStatus());
        assertTrue(has(info, "does not contain the folder [postgres]", Rule.RuleStatus.FAILED));
        assertFalse(Files.exists(root.resolve("postgres")));
    }

    @Test
    void configureCreatesTheFolderThenChecksTheWriteAndLeavesNothingBehind(@TempDir Path root) throws Exception {
        Rule.RuleInfo info = run(root, true);

        assertEquals(Rule.RuleStatus.CORRECT, info.getStatus());
        assertTrue(has(info, "Blueberry can write in the folder [postgres]", Rule.RuleStatus.CORRECT));
        assertTrue(Files.isDirectory(root.resolve("postgres")));
        assertFalse(Files.exists(root.resolve("postgres").resolve("checkWrite")));
    }

    @Test
    void anExistingFolderIsCorrect(@TempDir Path root) throws Exception {
        Files.createDirectories(root.resolve("postgres"));
        Rule.RuleInfo info = run(root, false);

        assertEquals(Rule.RuleStatus.CORRECT, info.getStatus());
        assertTrue(has(info, "The container contains the folder [postgres]", Rule.RuleStatus.CORRECT));
        assertTrue(has(info, "Blueberry can write in the folder [postgres]", Rule.RuleStatus.CORRECT));
    }
}
