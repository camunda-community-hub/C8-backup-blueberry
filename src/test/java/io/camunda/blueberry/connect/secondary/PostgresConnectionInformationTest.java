package io.camunda.blueberry.connect.secondary;

import io.camunda.blueberry.platform.componentconfig.TestOrchestration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What pg_dump and pg_restore need comes from blueberry.secondarystorage.postgres.* only, never from the cluster
 */
class PostgresConnectionInformationTest {

    /**
     * The cluster says everything about its database (the JDBC url is an address inside the cluster): Blueberry must not use it
     */
    private static final String CLUSTER = "{\"propertySources\":[{\"name\":\"systemEnvironment\",\"properties\":{"
            + "\"CAMUNDA_DATA_SECONDARYSTORAGE_TYPE\":{\"value\":\"rdbms\"},"
            + "\"CAMUNDA_DATA_SECONDARYSTORAGE_RDBMS_URL\":{\"value\":\"jdbc:postgresql://postgres-secondary:5432/camunda_secondary\"},"
            + "\"CAMUNDA_DATA_SECONDARYSTORAGE_RDBMS_USERNAME\":{\"value\":\"camunda\"},"
            + "\"CAMUNDA_DATA_SECONDARYSTORAGE_RDBMS_PASSWORD\":{\"value\":\"camunda\"}}}]}";

    private static PostgresConnect connect() {
        return new PostgresConnect(TestOrchestration.build(Map.of(), CLUSTER));
    }

    /**
     * Port 1: nothing listens, the connection is refused at once
     */
    private static PostgresConnect configured(Path directory) {
        PostgresConnect connect = connect();
        TestFields.set(connect, "host", "localhost");
        TestFields.set(connect, "port", 1);
        TestFields.set(connect, "database", "camunda_secondary");
        TestFields.set(connect, "username", "camunda");
        TestFields.set(connect, "password", "secret");
        TestFields.set(connect, "backupDirectory", directory.toString());
        return connect;
    }

    private static SecondaryStorageInt.Check check(List<SecondaryStorageInt.Check> checks, String startsWith) {
        return checks.stream().filter(c -> c.action().startsWith(startsWith)).findFirst().orElseThrow();
    }

    @Test
    void theClusterIsNeverAskedForTheDatabaseTheUserOrThePassword() {
        PostgresConnect connect = connect();

        // nothing in blueberry.secondarystorage.postgres.*: the cluster says it all, and Blueberry still does not use it
        List<SecondaryStorageInt.Check> checks = connect.checkConnectionInformation();
        assertFalse(check(checks, "PostgreSQL database").success());
        assertTrue(check(checks, "PostgreSQL database").detail().contains("blueberry.secondarystorage.postgres.database"));
        assertFalse(check(checks, "PostgreSQL user").success());
        assertTrue(check(checks, "PostgreSQL user").detail().contains("blueberry.secondarystorage.postgres.username"));
        assertNotNull(connect.checkConfiguration());
        assertTrue(connect.checkConfiguration().contains("blueberry.secondarystorage.postgres.database"), connect.checkConfiguration());
    }

    @Test
    void everyParameterIsCheckedAndThenTheConnection(@TempDir Path directory) {
        List<SecondaryStorageInt.Check> checks = configured(directory).checkConnectionInformation();

        assertEquals(7, checks.size(), checks.toString());
        assertEquals("PostgreSQL host: [localhost] (blueberry.secondarystorage.postgres.host)", check(checks, "PostgreSQL host").action());
        assertTrue(check(checks, "PostgreSQL port").success());
        assertEquals("PostgreSQL database: [camunda_secondary] (blueberry.secondarystorage.postgres.database)", check(checks, "PostgreSQL database").action());
        assertEquals("PostgreSQL user: [camunda] (blueberry.secondarystorage.postgres.username)", check(checks, "PostgreSQL user").action());
        assertTrue(check(checks, "PostgreSQL password").success());
        assertTrue(check(checks, "PostgreSQL backup directory").success());
        // the password is never displayed
        assertFalse(checks.toString().contains("secret"));
        // nothing listens on the port 1: the login fails, and the message says where the address comes from
        SecondaryStorageInt.Check connection = check(checks, "Can't connect to PostgreSQL localhost:1/camunda_secondary as [camunda]");
        assertFalse(connection.success());
        assertTrue(connection.detail().contains("not the address the cluster uses"), connection.detail());
        assertNull(configured(directory).checkConfiguration());
    }

    @Test
    void hostAndPortHaveADefault() {
        PostgresConnect connect = connect();
        TestFields.set(connect, "host", "");
        TestFields.set(connect, "port", 0);

        List<SecondaryStorageInt.Check> checks = connect.checkConnectionInformation();
        assertTrue(check(checks, "PostgreSQL host").action().contains("[localhost]") && check(checks, "PostgreSQL host").action().contains("default"));
        assertTrue(check(checks, "PostgreSQL port").action().contains("[5432]") && check(checks, "PostgreSQL port").action().contains("default"));
    }

    @Test
    void theBackupDirectoryIsRequired() {
        PostgresConnect connect = connect();
        TestFields.set(connect, "backupDirectory", "");

        SecondaryStorageInt.Check directory = check(connect.checkConnectionInformation(), "PostgreSQL backup directory");
        assertFalse(directory.success());
        assertTrue(directory.detail().contains("blueberry.secondarystorage.postgres.backupDirectory"));
    }

    @Test
    void aBackupDirectoryWhichDoesNotExistYetIsCreatedAtTheFirstBackup(@TempDir Path parent) {
        PostgresConnect connect = connect();
        TestFields.set(connect, "backupDirectory", parent.resolve("postgres").resolve("dumps").toString());

        SecondaryStorageInt.Check directory = check(connect.checkConnectionInformation(), "PostgreSQL backup directory");
        assertTrue(directory.success(), directory.action());
        assertTrue(directory.action().contains("creates it at the first backup"));
    }

    @Test
    void thePasswordIsOptional(@TempDir Path directory) {
        PostgresConnect connect = configured(directory);
        TestFields.set(connect, "password", "");

        SecondaryStorageInt.Check password = check(connect.checkConnectionInformation(), "PostgreSQL password");
        assertTrue(password.success());
        assertTrue(password.action().contains("not set"));
    }

    @Test
    void withoutDatabaseOrUserNoConnectionIsTried() {
        // no database, no user: the verifications say what is missing, and there is no login to try
        List<SecondaryStorageInt.Check> checks = connect().checkConnectionInformation();
        assertTrue(checks.stream().noneMatch(c -> c.action().startsWith("Connect to") || c.action().startsWith("Can't connect")), checks.toString());
    }
}
