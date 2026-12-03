package io.camunda.blueberry.operation.restoration;

import io.camunda.blueberry.config.BlueberryConfig;
import io.camunda.blueberry.connect.OptimizeConnect;
import io.camunda.blueberry.connect.ZeebeRestApi;
import io.camunda.blueberry.connect.secondary.ElasticsearchRepositories;
import io.camunda.blueberry.connect.secondary.SecondaryStorageFactory;
import io.camunda.blueberry.exception.OperationException;
import io.camunda.blueberry.operation.OperationLog;
import io.camunda.blueberry.operation.backup.BackupCompleteness;
import io.camunda.blueberry.operation.backup.BackupManager;
import io.camunda.blueberry.platform.componentconfig.OrchestrationParameter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class RestoreManager {

    private final BackupManager backupManager;
    private final BlueberryConfig blueberryConfig;
    private final ZeebeRestApi zeebeRestApi;
    private final SecondaryStorageFactory secondaryStorageFactory;
    private final OptimizeConnect optimizeConnect;
    private final ElasticsearchRepositories repositories;
    private final OrchestrationParameter orchestrationParameter;
    Logger logger = LoggerFactory.getLogger(RestoreManager.class);
    private RestoreJob currentRestoreJob;

    public RestoreManager(BackupManager backupManager,
                          BlueberryConfig blueberryConfig,
                          ZeebeRestApi zeebeRestApi,
                          SecondaryStorageFactory secondaryStorageFactory,
                          OptimizeConnect optimizeConnect,
                          ElasticsearchRepositories repositories,
                          OrchestrationParameter orchestrationParameter) {
        this.orchestrationParameter = orchestrationParameter;
        this.backupManager = backupManager;
        this.blueberryConfig = blueberryConfig;
        this.zeebeRestApi = zeebeRestApi;
        this.secondaryStorageFactory = secondaryStorageFactory;
        this.optimizeConnect = optimizeConnect;
        this.repositories = repositories;
    }

    public RestorePreflight.Result preflight(long backupId) throws OperationException {
        List<BackupCompleteness.Detail> details = backupManager.getBackupCompletenessDetails();
        boolean continuous = orchestrationParameter.getBackupContinuous() == OrchestrationParameter.BackupMode.CONTINUOUS;
        return RestorePreflight.evaluate(backupId, details, continuous);
    }

    /**
     * blueberry.restore.execution: the configuration allows the live restore
     */
    public boolean isExecutionConfigured() {
        return blueberryConfig.isRestoreExecutionEnabled();
    }

    /**
     * Put the cluster in recovery mode (PATCH /v2/mode?mode=RECOVERING): Zeebe stops processing. Used when the user restores the secondary
     * storage by himself. Only when the live restore is allowed (blueberry.restore.execution).
     *
     * @return what the cluster answered: status and body
     */
    public Map<String, Object> enterRecoveryMode() throws OperationException {
        if (!isExecutionConfigured()) {
            throw new OperationException(null, 400, "Restore not allowed", "The live restore is off: set blueberry.restore.execution to true.");
        }
        ZeebeRestApi.RestResult result = zeebeRestApi.changeMode(RestoreJob.MODE_RECOVERING);
        Map<String, Object> answer = new java.util.HashMap<>();
        answer.put("status", result.status());
        answer.put("success", result.isSuccess());
        answer.put("answer", result.raw() == null ? "" : result.raw());
        return answer;
    }

    /**
     * The cluster goes back to the normal mode (PATCH /v2/mode?mode=PROCESSING): Zeebe processes again.
     *
     * @return what the cluster answered: status and body
     */
    public Map<String, Object> returnToProcessing() throws OperationException {
        if (!isExecutionConfigured()) {
            throw new OperationException(null, 400, "Restore not allowed", "The live restore is off: set blueberry.restore.execution to true.");
        }
        ZeebeRestApi.RestResult result = zeebeRestApi.changeMode(RestoreJob.MODE_PROCESSING);
        Map<String, Object> answer = new java.util.HashMap<>();
        answer.put("status", result.status());
        answer.put("success", result.isSuccess());
        answer.put("answer", result.raw() == null ? "" : result.raw());
        return answer;
    }

    /**
     * @return RECOVERING, PROCESSING or UNKNOWN
     */
    public String getMode() {
        return zeebeRestApi.getMode();
    }

    public boolean isLiveRestoreEnabled() {
        return blueberryConfig.isRestoreExecutionEnabled();
    }

    public synchronized void startRestoration(long backupId) throws OperationException {
        startRestoration(backupId, null, true);
    }

    /**
     * @param restoreSecondaryMode    what the user chose for "Restore Secondary Storage": "manual" or "blueberry" (Search Last Secondary Backup)
     * @param restoreSecondaryStorage Blueberry restores the secondary storage (the checkbox "Restore secondary storage")
     */
    public synchronized void startRestoration(long backupId, String restoreSecondaryMode, boolean restoreSecondaryStorage) throws OperationException {
        if (!blueberryConfig.isRestoreExecutionEnabled()) {
            throw new OperationException(OperationException.BLUEBERRYERRORCODE.CHECK, 400,
                    "Restore disabled",
                    "Live restore is off. Set blueberry.restore.execution=true to let Blueberry restore backup " + backupId
                            + ": the cluster is put in recovery mode, the data is deleted and restored.");
        }
        if (currentRestoreJob != null
                && currentRestoreJob.getJobStatus() == RestoreJob.JOBSTATUS.INPROGRESS) {
            throw new OperationException(null, 409, "Restore in progress",
                    "Restore already in progress for backup " + currentRestoreJob.getBackupId());
        }

        RestorePreflight.Result preflight = preflight(backupId);
        if (!preflight.allowed()) {
            throw new OperationException(null, 400, "Restore not allowed", preflight.message());
        }

        // The names of the repositories are read now, while Optimize answers: the restore stops it. Same rule as the backup
        // (the actuator, else the configuration)
        repositories.refresh();

        // The identification of the backup of the secondary storage: Blueberry restores it, and the backups are continuous
        OrchestrationParameter.BackupMode backupMode = orchestrationParameter.getBackupContinuous();
        boolean identify = restoreSecondaryStorage && "blueberry".equalsIgnoreCase(restoreSecondaryMode)
                && backupMode == OrchestrationParameter.BackupMode.CONTINUOUS;
        List<BackupCompleteness.Detail> allBackups = identify ? backupManager.getBackupCompletenessDetails() : List.of();

        RestoreJob job = new RestoreJob(optimizeConnect, zeebeRestApi, secondaryStorageFactory, new OperationLog(),
                2000, blueberryConfig.getRestoreZeebeTimeoutSeconds());
        currentRestoreJob = job;
        Thread thread = new Thread(() -> {
            try {
                job.restore(backupId, identify, restoreSecondaryStorage, backupMode, allBackups);
            } catch (Exception e) {
                logger.error("Restore failed for backup {} (consistent: {})", backupId, job.isConsistent(), e);
            }
        });
        thread.setName("blueberry-restore-" + backupId);
        thread.start();
    }

    public RestoreJob getCurrentRestorationJob() {
        return currentRestoreJob;
    }
}
