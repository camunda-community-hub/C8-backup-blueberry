package io.camunda.blueberry.api;

import io.camunda.blueberry.platform.componentconfig.OrchestrationParameter;
import io.camunda.blueberry.platform.componentconfig.TestOrchestration;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BackupRestControllerTest {

    private static final String ENV = "{\"propertySources\":[{\"name\":\"systemEnvironment\",\"properties\":{"
            + "\"CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_CONTINUOUS\":{\"value\":\"true\"},"
            + "\"CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_SCHEDULE\":{\"value\":\"PT30M\"}}}]}";

    @Test
    void theParametersComeFromTheClusterThenFromTheConfiguration() {
        BackupRestController controller = new BackupRestController(null, null,
                TestOrchestration.build(Map.of("backupRetentionWindow", "P7D", "backupSchedule", "PT10M"), ENV));

        Map<String, Object> parameter = controller.backupParameter();

        assertEquals(OrchestrationParameter.BackupMode.CONTINUOUS, field(parameter, "backupmode", "value"));
        assertEquals("Backup mode", field(parameter, "backupmode", "name"));
        assertEquals("ACTUATOR", field(parameter, "backupmode", "origine"));
        assertEquals("CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_CONTINUOUS", field(parameter, "backupmode", "parameter"));
        // the cluster wins over the configuration
        assertEquals("PT30M", field(parameter, "scheduler", "value"));
        assertEquals("ACTUATOR", field(parameter, "scheduler", "origine"));
        // not in the cluster: the configuration
        assertEquals("P7D", field(parameter, "retention", "value"));
        assertEquals("CONFIG", field(parameter, "retention", "origine"));
    }

    @Test
    void manualModeAndUnknownValues() {
        BackupRestController controller = new BackupRestController(null, null,
                TestOrchestration.build(Map.of("backupContinuous", "false"), null));

        Map<String, Object> parameter = controller.backupParameter();

        assertEquals(OrchestrationParameter.BackupMode.MANUAL, field(parameter, "backupmode", "value"));
        assertEquals("CONFIG", field(parameter, "backupmode", "origine"));
        assertEquals("", field(parameter, "scheduler", "value"));
        assertEquals("", field(parameter, "scheduler", "origine"));
    }

    @Test
    void theSchedulerAndTheRetentionAreBlankInManualMode() {
        // the configuration of Blueberry gives values, but the cluster is in manual mode: they are not used
        BackupRestController controller = new BackupRestController(null, null,
                TestOrchestration.build(Map.of("backupContinuous", "false", "backupSchedule", "PT10M", "backupRetentionWindow", "P7D"), null));

        Map<String, Object> parameter = controller.backupParameter();

        assertEquals(OrchestrationParameter.BackupMode.MANUAL, field(parameter, "backupmode", "value"));
        assertEquals("", field(parameter, "scheduler", "value"));
        assertEquals("", field(parameter, "scheduler", "origine"));
        assertEquals("", field(parameter, "retention", "value"));
        assertEquals("", field(parameter, "retention", "origine"));
    }

    /**
     * A field of a parameter of the answer: {"backupmode": {"name":..., "value":..., "origine":..., "parameter":...}}
     */
    @SuppressWarnings("unchecked")
    private static Object field(Map<String, Object> parameter, String key, String field) {
        return ((Map<String, Object>) parameter.get(key)).get(field);
    }
}
