package io.camunda.blueberry.platform.rule;

import io.camunda.blueberry.platform.componentconfig.OrchestrationParameter;
import io.camunda.blueberry.platform.componentconfig.TestOrchestration;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuleOrchestrationSchedulerTest {

    private static Rule.RuleInfo check(Map<String, String> configuration) {
        // the actuator can't be reached: the values come from the configuration
        return new RuleOrchestrationScheduler(TestOrchestration.build(configuration, null)).check();
    }

    private static Rule.RuleInfo.Tuple verification(Rule.RuleInfo info, String startsWith) {
        return info.getListVerifications().stream().filter(v -> v.action() != null && v.action().startsWith(startsWith)).findFirst().orElseThrow();
    }

    @Test
    void theModeIsAnInfoWhateverItsValue() {
        for (Map<String, String> configuration : new Map[]{Map.of(), Map.of("backupContinuous", "false", OrchestrationParameter.SECONDARY_STORAGE.name(), "elasticsearch")}) {
            Rule.RuleInfo info = check(configuration);
            assertEquals(Rule.RuleStatus.INFO, info.getListVerifications().get(0).actionStatus());
            assertEquals(Rule.RuleStatus.CORRECT, info.getStatus());
        }
        // mode unknown: nothing else is said
        assertEquals(1, check(Map.of()).getListVerifications().size());
    }

    @Test
    void continuousModeIsAnInformationAndTheRetentionPeriodIsChecked() {
        Rule.RuleInfo info = check(Map.of("backupContinuous", "true", "backupSchedule", "PT10M", "backupRetentionWindow", "P7D", OrchestrationParameter.SECONDARY_STORAGE.name(), "elasticsearch"));

        assertEquals("Backup mode: CONTINUOUS [true] source config-(backupContinuous)", info.getListVerifications().get(0).action());
        assertTrue(info.getListVerifications().get(0).error().contains("Zeebe run backups by itself"));
        // where the value comes from: the key of the configuration, the cluster does not answer in this test
        assertEquals("config:backupContinuous", info.getListVerifications().get(0).command());
        assertEquals("Orchestration Backup retention period: [P7D] source config-(backupRetentionWindow)", verification(info, "Orchestration Backup retention period").action());
        assertEquals("config:backupRetentionWindow", verification(info, "Orchestration Backup retention period").command());
    }

    @Test
    void continuousModeWithSchedulerAndRetentionIsCorrect() {
        Rule.RuleInfo info = check(Map.of("backupContinuous", "true", "backupSchedule", "PT10M", "backupRetentionWindow", "P7D", OrchestrationParameter.SECONDARY_STORAGE.name(), "elasticsearch"));

        assertEquals(Rule.RuleStatus.CORRECT, verification(info, "Backup scheduler").actionStatus());
        assertEquals("Backup scheduler: [PT10M] source config-(backupSchedule)", verification(info, "Backup scheduler").action());
        assertEquals(Rule.RuleStatus.CORRECT, verification(info, "Orchestration Backup retention period").actionStatus());
        assertEquals(Rule.RuleStatus.CORRECT, info.getStatus());
    }

    @Test
    void continuousModeWithoutSchedulerIsAnError() {
        Rule.RuleInfo info = check(Map.of("backupContinuous", "true", "backupRetentionWindow", "P7D", OrchestrationParameter.SECONDARY_STORAGE.name(), "elasticsearch"));

        assertEquals(Rule.RuleStatus.FAILED, verification(info, "Backup scheduler").actionStatus());
        assertEquals(Rule.RuleStatus.CORRECT, verification(info, "Orchestration Backup retention period").actionStatus());
        assertEquals(Rule.RuleStatus.FAILED, info.getStatus());
    }

    @Test
    void continuousModeWithoutRetentionIsAnError() {
        Rule.RuleInfo info = check(Map.of("backupContinuous", "true", "backupSchedule", "PT10M", OrchestrationParameter.SECONDARY_STORAGE.name(), "elasticsearch"));

        assertEquals(Rule.RuleStatus.CORRECT, verification(info, "Backup scheduler").actionStatus());
        assertEquals(Rule.RuleStatus.FAILED, verification(info, "Orchestration Backup retention period").actionStatus());
        assertEquals(Rule.RuleStatus.FAILED, info.getStatus());
    }

    @Test
    void elasticsearchOrOpensearch_ZeebeBacksUpTheSecondaryStorage() {
        for (String mode : new String[]{"false", "true"}) {
            for (String storage : new String[]{"elasticsearch", "opensearch"}) {
                Rule.RuleInfo info = check(Map.of("backupContinuous", mode, "backupSchedule", "PT10M", "backupRetentionWindow", "P7D", OrchestrationParameter.SECONDARY_STORAGE.name(), storage));

                Rule.RuleInfo.Tuple tuple = verification(info, ("true".equals(mode) ? "CONTINUOUS" : "MANUAL") + " mode, secondary storage [" + storage + "] source config-(secondaryStorage.type)");
                assertEquals(Rule.RuleStatus.CORRECT, tuple.actionStatus());
                assertTrue(tuple.action().endsWith("Zeebe will execute the backup on the secondary storage"));
            }
        }
    }

    @Test
    void rdbmsInManualModeZeebeMustBePaused() {
        Rule.RuleInfo info = check(Map.of("backupContinuous", "false", OrchestrationParameter.SECONDARY_STORAGE.name(), "rdbms"));

        Rule.RuleInfo.Tuple tuple = verification(info, "MANUAL mode, secondary storage [rdbms] source config-(secondaryStorage.type)");
        assertEquals(Rule.RuleStatus.INFO, tuple.actionStatus());
        assertTrue(tuple.error().contains("pause Zeebe"));
        assertEquals(Rule.RuleStatus.CORRECT, info.getStatus());
    }

    @Test
    void rdbmsInContinuousModeABackupMustExistInTheRetentionPeriod() {
        Rule.RuleInfo info = check(Map.of("backupContinuous", "true", "backupSchedule", "PT10M", "backupRetentionWindow", "P7D", OrchestrationParameter.SECONDARY_STORAGE.name(), "rdbms"));

        Rule.RuleInfo.Tuple tuple = verification(info, "CONTINUOUS mode, secondary storage [rdbms] source config-(secondaryStorage.type)");
        assertEquals(Rule.RuleStatus.INFO, tuple.actionStatus());
        assertTrue(tuple.error().contains("independently of Zeebe"));
        assertTrue(tuple.error().contains("last [P7D]"));
    }

    @Test
    void unknownSecondaryStorageIsAnInformation() {
        Rule.RuleInfo info = check(Map.of("backupContinuous", "false"));

        assertEquals(Rule.RuleStatus.INFO, verification(info, "MANUAL mode, secondary storage [] source config-(secondaryStorage.type)").actionStatus());
    }
}


