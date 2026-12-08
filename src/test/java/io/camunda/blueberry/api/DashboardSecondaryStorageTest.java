package io.camunda.blueberry.api;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DashboardSecondaryStorageTest {

    @Test
    void aDatabaseIsRdbmsSlashTypeSlashVersion() {
        assertEquals("rdbms/postgres/15.4", DashboardRestController.describeSecondaryStorage("rdbms", "postgres", "Postgres", true, "15.4"));
        assertEquals("rdbms/sqlserver/16.00.1000", DashboardRestController.describeSecondaryStorage("rdbms", "sqlserver", "SqlServer", true, " 16.00.1000 "));
    }

    @Test
    void theTypeComesFromTheStorageWhenTheJdbcUrlDoesNotGiveIt() {
        assertEquals("rdbms/postgres/15.4", DashboardRestController.describeSecondaryStorage("postgres", "", "Postgres", true, "15.4"));
        assertEquals("rdbms/postgres/15.4", DashboardRestController.describeSecondaryStorage("rdbms", "rdbms", "Postgres", true, "15.4"));
    }

    @Test
    void theVersionIsLeftOutWhenTheDatabaseDoesNotAnswer() {
        assertEquals("rdbms/postgres", DashboardRestController.describeSecondaryStorage("rdbms", "postgres", "Postgres", true, ""));
    }

    @Test
    void elasticsearchIsDisplayedAsTheClusterSaysIt() {
        assertEquals("elasticsearch", DashboardRestController.describeSecondaryStorage("elasticsearch", "elasticsearch", "", false, ""));
    }
}
