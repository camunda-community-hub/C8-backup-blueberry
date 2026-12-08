package io.camunda.blueberry.platform.componentconfig;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The database name is read in the JDBC url of the cluster (Configuration card, line "Database")
 */
class DatabaseNameOfJdbcUrlTest {

    @Test
    void postgres() {
        assertEquals("camunda_secondary", OrchestrationParameter.databaseNameOfJdbcUrl("jdbc:postgresql://postgres-secondary:5432/camunda_secondary"));
        assertEquals("camunda_secondary", OrchestrationParameter.databaseNameOfJdbcUrl("jdbc:postgresql://host:5432/camunda_secondary?ssl=false"));
    }

    @Test
    void sqlServer() {
        assertEquals("camunda_secondary", OrchestrationParameter.databaseNameOfJdbcUrl("jdbc:sqlserver://mssql-secondary:1433;databaseName=camunda_secondary;encrypt=false"));
        assertEquals("camunda", OrchestrationParameter.databaseNameOfJdbcUrl("jdbc:sqlserver://host:1433;DATABASE=camunda"));
    }

    @Test
    void noDatabase() {
        assertEquals("", OrchestrationParameter.databaseNameOfJdbcUrl("jdbc:sqlserver://host:1433;encrypt=false"));
        assertEquals("", OrchestrationParameter.databaseNameOfJdbcUrl(""));
        assertEquals("", OrchestrationParameter.databaseNameOfJdbcUrl(null));
        assertEquals("", OrchestrationParameter.databaseNameOfJdbcUrl("http://host/x"));
    }
}
