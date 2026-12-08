package io.camunda.blueberry.connect.secondary;

import io.camunda.blueberry.platform.componentconfig.TestOrchestration;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What Blueberry needs to reach SQL Server comes from blueberry.secondarystorage.sqlserver.* only, never from the cluster
 */
class SqlServerConnectionInformationTest {

    private static SecondaryStorageInt.Check check(List<SecondaryStorageInt.Check> checks, String startsWith) {
        return checks.stream().filter(c -> c.action().startsWith(startsWith)).findFirst().orElseThrow();
    }

    @Test
    void nothingIsSetEverythingRequiredIsReported() {
        SqlServerConnect connect = new SqlServerConnect(TestOrchestration.build(Map.of(), null));

        List<SecondaryStorageInt.Check> checks = connect.checkConnectionInformation();

        assertFalse(check(checks, "SQL Server url").success());
        assertFalse(check(checks, "SQL Server user").success());
        assertFalse(check(checks, "SQL Server database").success());
        assertFalse(check(checks, "SQL Server backup path").success());
        // the password is optional
        assertTrue(check(checks, "SQL Server password").success());
        // no url: no connection to try
        assertTrue(checks.stream().noneMatch(c -> c.action().startsWith("Connect to") || c.action().startsWith("Can't connect")), checks.toString());
    }

    @Test
    void aCompleteConfigurationIsCheckedWithARealConnection() {
        SqlServerConnect connect = new SqlServerConnect(TestOrchestration.build(Map.of(), null));
        TestFields.set(connect, "url", "jdbc:sqlserver://localhost:1;encrypt=false");
        TestFields.set(connect, "username", "sa");
        TestFields.set(connect, "password", "secret");
        TestFields.set(connect, "database", "camunda");
        TestFields.set(connect, "backupPath", "/var/opt/mssql/backup");

        List<SecondaryStorageInt.Check> checks = connect.checkConnectionInformation();

        assertEquals(6, checks.size(), checks.toString());
        assertEquals("SQL Server user: [sa] (blueberry.secondarystorage.sqlserver.username)", check(checks, "SQL Server user").action());
        assertTrue(check(checks, "SQL Server url").success());
        assertTrue(check(checks, "SQL Server database").success());
        assertTrue(check(checks, "SQL Server backup path").success());
        assertFalse(checks.toString().contains("secret"));
        // nothing listens on the port 1 (or the driver is not there): the connection fails and says so
        assertFalse(check(checks, "Can't connect to SQL Server").success());
        assertEquals("", connect.checkConfiguration() == null ? "" : connect.checkConfiguration());
    }

    @Test
    void theUrlMustBeASqlServerUrl() {
        SqlServerConnect connect = new SqlServerConnect(TestOrchestration.build(Map.of(), null));
        TestFields.set(connect, "url", "jdbc:postgresql://localhost/camunda");

        assertFalse(check(connect.checkConnectionInformation(), "SQL Server url").success());
    }
}
