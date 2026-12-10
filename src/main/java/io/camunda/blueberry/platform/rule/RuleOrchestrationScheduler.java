package io.camunda.blueberry.platform.rule;

import io.camunda.blueberry.platform.componentconfig.OrchestrationParameter;
import io.camunda.blueberry.platform.componentconfig.ParameterDefinition;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * The backup schedule of the orchestration cluster (Zeebe).
 * <ol>
 *     <li>Backup mode (CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_CONTINUOUS): an information, whatever the value</li>
 *     <li>CONTINUOUS: a scheduler (CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_SCHEDULE) must be set</li>
 *     <li>CONTINUOUS: a backup retention period (CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_RETENTION_WINDOW) must be set</li>
 * </ol>
 * In MANUAL mode, nobody starts or removes the backups but Blueberry (or the operator): the scheduler and the retention period
 * are not checked. Each verification gives the value in [] and its origin in ().
 */
@Component
public class RuleOrchestrationScheduler implements Rule {
    private final OrchestrationParameter orchestrationParameter;

    RuleOrchestrationScheduler(OrchestrationParameter orchestrationParameter) {
        this.orchestrationParameter = orchestrationParameter;
    }

    @Override
    public boolean validRule() {
        return true;
    }


    @Override
    public String getName() {
        return "Orchestration Scheduler";
    }

    @Override
    public String getExplanations() {
        return "In continous mode (continuous mode: " + OrchestrationParameter.BACKUP_CONTINUOUS.envName() + "=true)., Zeebe take regularly some backup (" + OrchestrationParameter.BACKUP_SCHEDULE.envName() + ") and a retention period "
                + "(" + OrchestrationParameter.BACKUP_RETENTION_WINDOW.envName() + ") must be defined. The rule checks that both are defined. "
                + "In manual mode, the backups are started by Blueberry (or the operator), and these two values are not used.";
    }

    @Override
    public List<String> getUrlDocumentation() {
        return List.of("https://docs.camunda.io/docs/self-managed/operational-guides/backup-restore/backup-and-restore/");
    }

    @Override
    public RuleInfo check() {
        RuleInfo ruleInfo = new RuleInfo(this);

        // 1. The mode: an information, whatever the result
        OrchestrationParameter.BackupMode mode = orchestrationParameter.getBackupContinuous();
        String retention = orchestrationParameter.getParameterString(OrchestrationParameter.BACKUP_RETENTION_WINDOW);
        ruleInfo.addInfo(1, "Backup mode: " + mode + " " + orchestrationParameter.getParameter(OrchestrationParameter.BACKUP_CONTINUOUS).getHumanInformation(),
                orchestrationParameter.getParameter(OrchestrationParameter.BACKUP_CONTINUOUS).getOriginCommand(),
                mode.equals(OrchestrationParameter.BackupMode.UNKNOWN) ? "The cluster does not define " + OrchestrationParameter.BACKUP_CONTINUOUS.envName()
                        : mode.equals(OrchestrationParameter.BackupMode.CONTINUOUS)
                        ? "Zeebe run backups by itself."
                        : "The backups are started by Blueberry (or the operator)");

        // 2. The mode and the secondary storage: who backs up the secondary storage?
        checkSecondaryStorage(ruleInfo, mode, retention);

        if (mode.equals(OrchestrationParameter.BackupMode.CONTINUOUS)) {
            // 3. The scheduler
            checkDefined(ruleInfo, 2, "Backup scheduler", OrchestrationParameter.BACKUP_SCHEDULE,
                    "The backup mode is CONTINUOUS: define a scheduler (" + OrchestrationParameter.BACKUP_SCHEDULE.envName() + ", for example PT1H)");
            // 4. The retention period
            checkDefined(ruleInfo, 3, "Orchestration Backup retention period", OrchestrationParameter.BACKUP_RETENTION_WINDOW,
                    "The backup mode is CONTINUOUS: define a retention period (" + OrchestrationParameter.BACKUP_RETENTION_WINDOW.envName() + ", for example P7D)");
        }

        if (ruleInfo.inProgress()) {
            ruleInfo.setStatus(RuleStatus.CORRECT);
        }
        return ruleInfo;
    }

    @Override
    public RuleInfo configure() {
        // Nothing to create: the values are defined in the environment of the cluster
        return check();
    }

    /**
     * The backup of the secondary storage according to the mode (there are two modes: the parameter is a boolean)
     * <ul>
     *     <li>Elasticsearch or OpenSearch: Zeebe takes the backup of the secondary storage (history backup), in both modes: CORRECT</li>
     *     <li>RDBMS, MANUAL: Zeebe must be paused while the database is backed up: INFO</li>
     *     <li>RDBMS, CONTINUOUS: the database can be backed up at any time, but a backup must exist in the retention period: INFO</li>
     * </ul>
     */
    private void checkSecondaryStorage(RuleInfo ruleInfo, OrchestrationParameter.BackupMode mode, String retention) {
        if (mode.equals(OrchestrationParameter.BackupMode.UNKNOWN)) {
            // the mode is not known: nothing to say
            return;
        }
        boolean continuous = mode.equals(OrchestrationParameter.BackupMode.CONTINUOUS);
        String modeLabel = mode.name();
        String value = orchestrationParameter.getParameterString(OrchestrationParameter.SECONDARY_STORAGE);
        String subject = modeLabel + " mode, secondary storage " + orchestrationParameter.getParameter(OrchestrationParameter.SECONDARY_STORAGE).getHumanInformation();

        if (value.isEmpty()) {
            ruleInfo.addInfo(4, subject, orchestrationParameter.getParameter(OrchestrationParameter.SECONDARY_STORAGE).getOriginCommand(),
                    "The secondary storage is not known: Blueberry can't say who backs it up");
            return;
        }

        String kind = orchestrationParameter.getSecondaryStorageName();
        boolean search = "elasticsearch".equalsIgnoreCase(kind) || "opensearch".equalsIgnoreCase(kind);
        if (search) {
            ruleInfo.addVerifications(4, subject + ": Zeebe will execute the backup on the secondary storage",
                    RuleStatus.CORRECT,
                    orchestrationParameter.getParameter(OrchestrationParameter.SECONDARY_STORAGE).getOriginCommand());
        } else if (!continuous) {
            ruleInfo.addInfo(4, subject, orchestrationParameter.getParameter(OrchestrationParameter.BACKUP_CONTINUOUS).getOriginCommand(),
                    "Attention, with RDBMS it is crucial in MANUAL mode to pause Zeebe, back up the RDBMS at this moment, "
                            + "then unpause Zeebe");
        } else {
            ruleInfo.addInfo(4, subject, orchestrationParameter.getParameter(OrchestrationParameter.BACKUP_CONTINUOUS).getOriginCommand(),
                    "An RDBMS backup can be taken at any time, independently of Zeebe, but a backup must be taken in the last ["
                            + retention + "] (backup retention period)");
        }
    }

    private void checkDefined(RuleInfo ruleInfo, int verificationId, String label, ParameterDefinition definition, String error) {
        String value = orchestrationParameter.getParameterString(definition);
        String action = label + ": " + orchestrationParameter.getParameter(definition).getHumanInformation();
        if (value.isEmpty()) {
            ruleInfo.addVerificationsWithError(verificationId, action, RuleStatus.FAILED, orchestrationParameter.getParameter(definition).getOriginCommand(), error);
            ruleInfo.addError(error);
            ruleInfo.setStatus(RuleStatus.FAILED);
        } else {
            ruleInfo.addVerifications(verificationId, action, RuleStatus.CORRECT, orchestrationParameter.getParameter(definition).getOriginCommand());
        }
    }

}



