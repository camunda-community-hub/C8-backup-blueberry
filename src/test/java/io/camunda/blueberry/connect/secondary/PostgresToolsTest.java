package io.camunda.blueberry.connect.secondary;

import io.camunda.blueberry.platform.componentconfig.OrchestrationParameter;
import io.camunda.blueberry.platform.componentconfig.TestOrchestration;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PostgresToolsTest {

    private static PostgresConnect connect(String pgDump, String pgRestore) {
        PostgresConnect connect = new PostgresConnect(TestOrchestration.build(Map.of(OrchestrationParameter.SECONDARY_STORAGE.name(), "postgres"), null));
        TestFields.set(connect, "host", "localhost");
        TestFields.set(connect, "port", 1);
        TestFields.set(connect, "database", "camunda");
        TestFields.set(connect, "pgDump", pgDump);
        TestFields.set(connect, "pgRestore", pgRestore);
        return connect;
    }

    @Test
    void oneCheckPerToolWithTheVersionFound() {
        // "java --version" works wherever the tests run: it stands for a tool which is reachable
        String javaExe = System.getProperty("java.home") + java.io.File.separator + "bin" + java.io.File.separator + "java";
        List<SecondaryStorageInt.Check> checks = connect(javaExe, javaExe).checkTools();

        assertEquals(2, checks.size());
        for (SecondaryStorageInt.Check check : checks) {
            assertTrue(check.success(), check.detail());
            assertTrue(check.action().contains("version:"), check.action());
            assertTrue(check.command().endsWith("--version"), check.command());
        }
        assertTrue(checks.get(0).action().startsWith("Tool pg_dump"));
        assertTrue(checks.get(1).action().startsWith("Tool pg_restore"));
    }

    @Test
    void aToolWhichIsNotThereIsReportedWithTheWayToFixIt() {
        List<SecondaryStorageInt.Check> checks = connect("no-such-tool-pgdump", "pg_restore_not_installed_here").checkTools();

        assertEquals(2, checks.size());
        assertFalse(checks.get(0).success());
        assertTrue(checks.get(0).detail().contains("blueberry.secondarystorage.postgres.pgDump"), checks.get(0).detail());
        assertFalse(checks.get(1).success());
        assertTrue(checks.get(1).detail().contains("blueberry.secondarystorage.postgres.pgRestore"), checks.get(1).detail());
    }

    @Test
    void withoutTheVariablesTheNameOfTheToolIsUsed() {
        // blank variables: the tools are searched in the PATH under their own name
        List<SecondaryStorageInt.Check> checks = connect("", null).checkTools();
        assertTrue(checks.get(0).command().startsWith("pg_dump"), checks.get(0).command());
        assertTrue(checks.get(1).command().startsWith("pg_restore"), checks.get(1).command());
    }

    @Test
    void majorVersionIsTheFirstNumber() {
        assertEquals("17", PostgresConnect.majorVersion("pg_dump (PostgreSQL) 17.4"));
        assertEquals("15", PostgresConnect.majorVersion("15.8 (Debian 15.8-1.pgdg120+1)"));
        assertEquals("", PostgresConnect.majorVersion("no number"));
        assertEquals("", PostgresConnect.majorVersion(null));
    }

    @Test
    void aToolOfAnotherVersionThanTheServerFails() {
        // "java --version" says the major version of the JDK: it stands for a tool
        String javaExe = System.getProperty("java.home") + java.io.File.separator + "bin" + java.io.File.separator + "java";
        String jdkMajor = PostgresConnect.majorVersion(System.getProperty("java.version"));

        PostgresConnect other = connect(javaExe, javaExe);
        TestFields.set(other, "connectionVersion", (Integer.parseInt(jdkMajor) + 1) + ".1");
        for (SecondaryStorageInt.Check check : other.checkTools()) {
            assertFalse(check.success());
            assertTrue(check.action().contains("is not the version of the PostgreSQL server"), check.action());
        }

        PostgresConnect same = connect(javaExe, javaExe);
        TestFields.set(same, "connectionVersion", jdkMajor + ".1");
        for (SecondaryStorageInt.Check check : same.checkTools()) {
            assertTrue(check.success(), check.detail());
        }
    }

    @Test
    void theVersionOfTheDatabaseIsEmptyWhenItDoesNotAnswer() {
        // nothing listens on the port 1
        assertEquals("", connect("pg_dump", "pg_restore").getDatabaseVersion());
    }
}


