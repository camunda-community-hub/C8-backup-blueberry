package io.camunda.blueberry.connect.secondary;

import io.camunda.blueberry.platform.componentconfig.OrchestrationParameter;

import io.camunda.blueberry.platform.componentconfig.TestOrchestration;
import io.camunda.blueberry.connect.BackupInfo;
import io.camunda.blueberry.connect.container.ContainerFactory;
import io.camunda.blueberry.connect.container.ContainerFilesystem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PostgresConnectTest {

    /**
     * Postgres is the secondary storage given by the configuration (the actuator does not answer)
     */
    private static PostgresConnect connect(String configuredStorage, String directory) {
        PostgresConnect connect = new PostgresConnect(TestOrchestration.build(Map.of(OrchestrationParameter.SECONDARY_STORAGE.name(), configuredStorage), null));
        TestFields.set(connect, "host", "db.example.com");
        TestFields.set(connect, "port", 5433);
        TestFields.set(connect, "database", "camunda");
        TestFields.set(connect, "username", "camunda_user");
        TestFields.set(connect, "password", "s3cret");
        TestFields.set(connect, "localDirectory", directory);
        TestFields.set(connect, "pgDump", "pg_dump");
        TestFields.set(connect, "pgRestore", "pg_restore");
        return connect;
    }

    @Test
    void theBackupCommandUsesTheCustomFormatAndNeverTheSecret() {
        List<String> command = connect("postgres", "/backups").backupCommand(Path.of("/backups/camunda_7.dump.part"));

        assertEquals("pg_dump", command.get(0));
        assertTrue(command.contains("--host=db.example.com"));
        assertTrue(command.contains("--port=5433"));
        assertTrue(command.contains("--username=camunda_user"));
        assertTrue(command.contains("--dbname=camunda"));
        assertTrue(command.contains("--format=custom"));
        assertTrue(command.contains("--no-password"));
        assertTrue(command.stream().anyMatch(a -> a.startsWith("--file=") && a.endsWith("camunda_7.dump.part")));
        assertFalse(String.join(" ", command).contains("s3cret"), "the password must not be in the command line");
    }

    @Test
    void theRestoreCommandReplacesTheObjectsInOneTransaction() {
        List<String> command = connect("postgres", "/backups").restoreCommand(Path.of("/backups/camunda_7.dump"));

        assertEquals("pg_restore", command.get(0));
        assertTrue(command.contains("--clean"));
        assertTrue(command.contains("--if-exists"));
        assertTrue(command.contains("--single-transaction"));
        assertTrue(command.get(command.size() - 1).endsWith("camunda_7.dump"));
        assertFalse(String.join(" ", command).contains("s3cret"));
    }

    @Test
    void theNameOfTheFileGivesTheBackupId() {
        assertEquals(42L, PostgresConnect.parseBackupId("camunda_42.dump"));
        assertNull(PostgresConnect.parseBackupId("camunda_42.dump.part"));
        assertNull(PostgresConnect.parseBackupId("camunda_x.dump"));
        assertNull(PostgresConnect.parseBackupId("other_42.dump"));
        assertNull(PostgresConnect.parseBackupId(null));
    }

    @Test
    void theNamesGivenToTheProgramsAreSimple() {
        assertNull(connect("postgres", "/b").checkConfiguration());

        PostgresConnect option = connect("postgres", "/b");
        TestFields.set(option, "database", "--help");
        assertNotNull(option.checkConfiguration());

        PostgresConnect space = connect("postgres", "/b");
        TestFields.set(space, "username", "a b");
        assertNotNull(space.checkConfiguration());

        assertNotNull(connect("postgres", "").checkConfiguration());
    }

    /**
     * Postgres with a container of the type filesystem: the folder "postgres" of containerRoot
     */
    static PostgresConnect connectWithContainer(Path localDirectory, Path containerRoot) {
        OrchestrationParameter parameters = TestOrchestration.build(Map.of(OrchestrationParameter.SECONDARY_STORAGE.name(), "postgres",
                "container.containerType", "filesystem", "container.filesystem.path", containerRoot.toString()), null);
        ContainerFactory factory = new ContainerFactory();
        TestFields.set(factory, "containers", List.of(new ContainerFilesystem(parameters)));
        PostgresConnect connect = connect("postgres", localDirectory.toString());
        TestFields.set(connect, "storageDirectory", "postgres");
        TestFields.set(connect, "secondaryStorageContainer", new SecondaryStorageContainer(parameters, factory));
        return connect;
    }

    @Test
    void theBackupsAreTheCompleteFilesOfTheFolderOfTheContainer(@TempDir Path directory, @TempDir Path local) throws Exception {
        Path folder = Files.createDirectories(directory.resolve("postgres"));
        Files.writeString(folder.resolve("camunda_3.dump"), "x");
        Files.writeString(folder.resolve("camunda_10.dump"), "x");
        // a backup in progress, and other files: not backups
        Files.writeString(folder.resolve("camunda_11.dump.part"), "x");
        Files.writeString(folder.resolve("notes.txt"), "x");

        List<BackupInfo> backups = connectWithContainer(local, directory).getListBackups();

        assertEquals(List.of(3L, 10L), backups.stream().map(b -> b.backupId).sorted().toList());
        assertTrue(backups.stream().allMatch(b -> b.status == BackupInfo.Status.COMPLETED && b.backupTime != null));
    }

    @Test
    void theListIsEmptyWhenPostgresIsNotTheSecondaryStorage(@TempDir Path directory) throws Exception {
        Files.writeString(directory.resolve("camunda_3.dump"), "x");
        assertTrue(connect("elasticsearch", directory.toString()).getListBackups().isEmpty());
    }

    @Test
    void theRestorableBackupIsInTheContainer(@TempDir Path directory, @TempDir Path local) throws Exception {
        Files.createDirectories(directory.resolve("postgres"));
        Files.writeString(directory.resolve("postgres").resolve("camunda_5.dump"), "x");
        PostgresConnect connect = connectWithContainer(local, directory);
        io.camunda.blueberry.operation.OperationLog log = new io.camunda.blueberry.operation.OperationLog();

        connect.checkRestorable(5, log);
        assertThrows(io.camunda.blueberry.exception.OperationException.class, () -> connect.checkRestorable(6, log));
    }

    @Test
    void thePurgeDeletesTheFileOfTheContainerAndALocalLeftover(@TempDir Path directory, @TempDir Path local) throws Exception {
        Files.createDirectories(directory.resolve("postgres"));
        Path inContainer = directory.resolve("postgres").resolve("camunda_5.dump");
        Path leftover = local.resolve("camunda_5.dump");
        Files.writeString(inContainer, "x");
        Files.writeString(leftover, "x");
        PostgresConnect connect = connectWithContainer(local, directory);
        io.camunda.blueberry.operation.OperationLog log = new io.camunda.blueberry.operation.OperationLog();

        connect.deleteBackup(5, log);
        assertFalse(Files.exists(inContainer));
        assertFalse(Files.exists(leftover));
        // nothing to delete anymore: not an error
        connect.deleteBackup(5, log);
    }

    @Test
    void postgresqlIsAnotherNameOfPostgres() {
        PostgresConnect connect = connect("postgresql", "/b");
        assertTrue(connect.isActive());
        assertTrue(connect.isDatabase());
        assertTrue(connect.supportsRestore());
        assertTrue(connect.getAliases().contains("postgresql"));
    }
}
