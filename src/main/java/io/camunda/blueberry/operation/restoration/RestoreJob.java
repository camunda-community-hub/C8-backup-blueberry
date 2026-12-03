package io.camunda.blueberry.operation.restoration;

import com.fasterxml.jackson.databind.JsonNode;
import io.camunda.blueberry.connect.BackupConnectInt;
import io.camunda.blueberry.operation.backup.BackupCompleteness;
import io.camunda.blueberry.connect.OptimizeConnect;
import io.camunda.blueberry.connect.ZeebeRestApi;
import io.camunda.blueberry.connect.secondary.SecondaryStorageFactory;
import io.camunda.blueberry.connect.secondary.SecondaryStorageInt;
import io.camunda.blueberry.exception.OperationException;
import io.camunda.blueberry.operation.OperationLog;
import io.camunda.blueberry.platform.componentconfig.OrchestrationParameter;

import java.util.ArrayList;
import java.util.List;

/**
 * Collect all operation of the restore. This is returned to the monitoring, or at the end of the execution
 * <p>
 * The restore follows the procedure of the documentation (Camunda 8.8 and over, the Restore API):
 * https://docs.camunda.io/docs/self-managed/operational-guides/backup-restore/backup-and-restore/
 * <ol>
 *   <li>Validate: the Zeebe backup is complete, the secondary storage has the backup</li>
 *   <li>Stop Optimize: its indices are deleted and restored with the others (Kubernetes or Docker, see ClusterConnect)</li>
 *   <li>PATCH /v2/mode?mode=RECOVERING: the brokers stop processing</li>
 *   <li>Restore the index templates (they must exist: Elasticsearch / OpenSearch as secondary storage, or Optimize used)</li>
 *   <li>Restore Optimize and the Zeebe records (Elasticsearch): delete their indices, restore their snapshots</li>
 *   <li>Restore the secondary storage (the cluster stays in recovery mode):
 *     <ul><li>Elasticsearch: dry run of the restore of Zeebe, delete the indices, restore the snapshots one by one</li>
 *     <li>A database: restore with the native tool of the database</li></ul></li>
 *   <li>POST /v2/restore {"backupIds": [id]} (after a dry run for a database), wait with GET /v2/restore</li>
 *   <li>The cluster leaves the recovery mode itself: check GET /v2/topology</li>
 *   <li>Restart Optimize</li>
 * </ol>
 * <p>
 * <b>Consistency</b>: {@link #isConsistent()} is true as long as the platform is in a state that works: unchanged, or restored.
 * It becomes false when the data starts to be replaced (the secondary storage is deleted), and true again when the restore of
 * Zeebe is finished. If the restore fails while it is false, the platform holds a mix of the current data and of the backup:
 * Optimize stays stopped, the cluster stays in recovery mode, and the last message of the log is an error that says so.
 * If it fails while it is true, Optimize is started again, and the cluster goes back to processing when nothing was changed.
 */
public class RestoreJob {

    public static final String MODE_RECOVERING = "RECOVERING";
    public static final String MODE_PROCESSING = "PROCESSING";
    public static final String STEP_0_IDENTIFICATION = "#0 Identification";
    public static final String STEP_1_VALIDATE = "#1 Validate";
    public static final String STEP_2_STOP_OPTIMIZE = "#2 Stop Optimize";
    public static final String STEP_3_RECOVERY_MODE = "#3 Recovery mode";
    public static final String STEP_4_RESTORE_OPTIMIZE = "#4 Restore Optimize snapshot";
    public static final String STEP_5_RESTORE_SECONDARY_STORAGE = "#5 Restore secondary storage";
    public static final String STEP_6_RESTORE_ZEEBE = "#6 Restore Zeebe";
    public static final String STEP_7_WAIT_PROCESSING = "#7 Wait for processing";
    public static final String STEP_8_RESTART_OPTIMIZE = "#8 Restart Optimize";
    /**
     * The steps of the restore, always in this order. The Restore page asks for this list (/api/restore/steps)
     */
    public static final List<String> STEPS = List.of(STEP_0_IDENTIFICATION, STEP_1_VALIDATE, STEP_2_STOP_OPTIMIZE, STEP_3_RECOVERY_MODE,
            STEP_4_RESTORE_OPTIMIZE, STEP_5_RESTORE_SECONDARY_STORAGE, STEP_6_RESTORE_ZEEBE, STEP_7_WAIT_PROCESSING,
            STEP_8_RESTART_OPTIMIZE);
    public static final int NUMBER_OF_STEPS = STEPS.size();
    /**
     * The documentation of the restore
     */
    public static final String RESTORE_DOC = "https://docs.camunda.io/docs/self-managed/operational-guides/backup-restore/backup-and-restore/";
    private final OptimizeConnect optimizeConnect;
    private final ZeebeRestApi rest;
    private final SecondaryStorageFactory secondaryStorageFactory;
    private final OperationLog operationLog;
    private final long pollMillis;
    private final int timeoutSeconds;
    private JOBSTATUS jobStatus = JOBSTATUS.PLANNED;
    private long backupId;
    /**
     * The marker of the consistency of the platform, see the description of the class
     */
    private boolean consistent = true;
    // The state of the run: set by restore(), used by the steps and by the failure handling
    private SecondaryStorageInt secondaryStorage;
    private long secondaryBackupId;
    private int optimizeReplicas = -1;
    private boolean optimizeStarted;
    private boolean recoveryModeRequested;
    private boolean optimizeUsed;
    private boolean dryRunDone;
    private boolean zeebeRestoreStarted;
    private boolean zeebeRestoreFinished;
    protected RestoreJob(OptimizeConnect optimizeConnect, ZeebeRestApi rest, SecondaryStorageFactory secondaryStorageFactory,
                         OperationLog operationLog, long pollMillis, int timeoutSeconds) {
        this.optimizeConnect = optimizeConnect;
        this.rest = rest;
        this.secondaryStorageFactory = secondaryStorageFactory;
        this.operationLog = operationLog;
        this.pollMillis = pollMillis;
        this.timeoutSeconds = timeoutSeconds;
    }

    static long changeId(ZeebeRestApi.RestResult result) {
        if (result.body() != null && result.body().has("changeId")) {
            return result.body().path("changeId").asLong(-1);
        }
        return -1;
    }

    /**
     * Every partition of the topology (brokers[].partitions[]) says RECOVERING
     */
    static boolean allPartitionsRecovering(JsonNode topology) {
        List<JsonNode> partitions = partitions(topology);
        return !partitions.isEmpty() && partitions.stream().allMatch(RestoreJob::isRecovering);
    }

    public static boolean anyPartitionRecovering(JsonNode topology) {
        return partitions(topology).stream().anyMatch(RestoreJob::isRecovering);
    }

    private static List<JsonNode> partitions(JsonNode topology) {
        List<JsonNode> partitions = new ArrayList<>();
        if (topology == null) {
            return partitions;
        }
        for (JsonNode broker : topology.path("brokers")) {
            for (JsonNode partition : broker.path("partitions")) {
                partitions.add(partition);
            }
        }
        return partitions;
    }

    /**
     * One of the values of the partition is RECOVERING (the name of the field is not fixed by the documentation)
     */
    private static boolean isRecovering(JsonNode partition) {
        for (JsonNode value : partition) {
            if (value.isTextual() && "RECOVERING".equalsIgnoreCase(value.asText())) {
                return true;
            }
        }
        return false;
    }

    private static String text(JsonNode node, String... names) {
        for (String name : names) {
            if (node.path(name).isTextual()) {
                return node.path(name).asText();
            }
        }
        return "";
    }

    /* ******************************************************************** */
    /*  Tools                                                               */
    /* ******************************************************************** */

    private static OperationException fail(int status, String title, String message) {
        return new OperationException(OperationException.BLUEBERRYERRORCODE.CHECK, status, title, message);
    }

    public JOBSTATUS getJobStatus() {
        return jobStatus;
    }

    public OperationLog getOperationLog() {
        return operationLog;
    }

    public long getBackupId() {
        return backupId;
    }

    /**
     * @return false when the data of the platform is partly replaced: the platform holds a mix of the current data and of the backup
     */
    public boolean isConsistent() {
        return consistent;
    }

    /**
     * Start a restore. It ends when the cluster is back, or throws the cause of the failure (after the failure is logged)
     */
    public void restore(long backupId) throws OperationException {
        restore(backupId, false, true, OrchestrationParameter.BackupMode.MANUAL, List.of());
    }

    /**
     * Start a restore
     *
     * @param backupId                 the backup to restore (Zeebe)
     * @param identifySecondaryBackup  true when the user chose "Search Last Secondary Backup" and the backups are CONTINUOUS: the secondary storage
     *                                 is restored from the last COMPLETE backup (the backup asked, else the first one before it)
     * @param restoreSecondaryStorage  true: Blueberry restores the secondary storage. false: the user did it (or does not want it), the step is skipped
     * @param backupMode               the backup mode of the cluster (MANUAL or CONTINUOUS)
     * @param allBackups               the backups with their completeness
     */
    public void restore(long backupId,
                        boolean identifySecondaryBackup,
                        boolean restoreSecondaryStorage,
                        OrchestrationParameter.BackupMode backupMode,
                        List<BackupCompleteness.Detail> allBackups) throws OperationException {
        operationLog.startOperation("Restore backup " + backupId, NUMBER_OF_STEPS);
        this.jobStatus = JOBSTATUS.INPROGRESS;
        this.backupId = backupId;
        this.consistent = true;

        // What was done: the failure handling depends on it
        this.secondaryStorage = null;
        this.secondaryBackupId = backupId; // the backup asked, or (identification) the last complete one before
        this.optimizeReplicas = -1; // replicas of Optimize before it was stopped. -1: Optimize was not stopped (not in the cluster)
        this.optimizeStarted = false;
        this.recoveryModeRequested = false;
        this.optimizeUsed = false;
        this.dryRunDone = false;
        this.zeebeRestoreStarted = false;
        this.zeebeRestoreFinished = false;

        try {

            // 0. Identification of the backup of the secondary storage
            operationLog.startOperationStep(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, STEP_0_IDENTIFICATION,
                    "Identify the backup of the secondary storage", RESTORE_DOC);
            if (identifySecondaryBackup) {
                step0Identification(allBackups);
            } else {
                operationLog.info(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, "Nothing to identify (it is needed when Blueberry restores the secondary storage, "
                        + "with the option 'Search Last Secondary Backup', and the backup mode is CONTINUOUS): the backup " + backupId + " is used");
            }

            // 1. Validate the backup and the cluster
            operationLog.startOperationStep(BackupConnectInt.COMPONENT.ZEEBE, STEP_1_VALIDATE, "Validate the backup and the cluster", RESTORE_DOC);
            step1ValidateCluster();
            step1ValidateZeebeBackup();
            step1ResolveSecondaryStorage(restoreSecondaryStorage);
            // Optimize is used when it is in the cluster. Asked now: once stopped, it does not answer any more
            optimizeUsed = optimizeConnect.isActive();
            boolean secondaryIsElastic = secondaryStorage != null && !secondaryStorage.isDatabase();
            if (restoreSecondaryStorage) {
                step1ValidateSecondaryBackup(identifySecondaryBackup, backupMode);
            }
            // The index templates (Elasticsearch / OpenSearch, Optimize) and the snapshots of Optimize: nothing is changed before all is checked
            step1ValidateTemplates(secondaryIsElastic);
            if (optimizeUsed) {
                step1ValidateOptimizeBackup();
            }

            // 2. Stop Optimize: its indices are deleted and restored with the others
            operationLog.startOperationStep(BackupConnectInt.COMPONENT.OPTIMIZE, STEP_2_STOP_OPTIMIZE, "Stop Optimize", RESTORE_DOC);
            step2StopOptimize();

            // 3. Recovery mode: the brokers stop processing
            operationLog.startOperationStep(BackupConnectInt.COMPONENT.ZEEBE, STEP_3_RECOVERY_MODE, "Enter the recovery mode", RESTORE_DOC);
            recoveryModeRequested = true;
            step3EnterRecoveryMode();

            // 4. Restore Optimize and the Zeebe records (Optimize reads them)
            operationLog.startOperationStep(BackupConnectInt.COMPONENT.OPTIMIZE, STEP_4_RESTORE_OPTIMIZE, "Restore Optimize snapshot", RESTORE_DOC);
            if (optimizeUsed) {
                step4RestoreOptimize(secondaryIsElastic);
            } else {
                operationLog.info(BackupConnectInt.COMPONENT.OPTIMIZE, "Optimize is not used: nothing to restore");
            }

            // 5. Restore the secondary storage
            if (restoreSecondaryStorage) {
                operationLog.startOperationStep(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, STEP_5_RESTORE_SECONDARY_STORAGE,
                        "Restore the secondary storage [" + secondaryStorage.getName() + "]", RESTORE_DOC);
                step5RestoreSecondaryStorage();
            } else {
                operationLog.startOperationStep(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, STEP_5_RESTORE_SECONDARY_STORAGE,
                        "Skip the restoration", null);
            }

            // 6. Restore Zeebe
            operationLog.startOperationStep(BackupConnectInt.COMPONENT.ZEEBE, STEP_6_RESTORE_ZEEBE, "Restore Zeebe", RESTORE_DOC);
            // When Blueberry does not restore the secondary storage, no dry run was done before: it is done now
            if (!restoreSecondaryStorage || secondaryStorage == null || secondaryStorage.isDatabase()) {
                // The restore of Zeebe reads the exporter position in the restored database
                dryRunRestoreZeebe("");
            }
            step6RestoreZeebe();

            // 7. The cluster leaves the recovery mode itself
            operationLog.startOperationStep(BackupConnectInt.COMPONENT.ZEEBE, STEP_7_WAIT_PROCESSING, "Wait for the end of the recovery mode", RESTORE_DOC);
            step7WaitProcessing();

            // 8. Restart Optimize, stopped by the step 2. It starts on the restored indices
            operationLog.startOperationStep(BackupConnectInt.COMPONENT.OPTIMIZE, STEP_8_RESTART_OPTIMIZE, "Restart Optimize", RESTORE_DOC);
            if (optimizeReplicas > 0) {
                step8RestartOptimize();
            } else {
                operationLog.info(optimizeConnect.getComponent(), "Optimize was not stopped by this restore: nothing to start");
            }

            operationLog.endOperation();
            this.jobStatus = JOBSTATUS.TERMINATED;
            operationLog.info(null, "The restore is done and must be validated manually: open Operate and Tasklist, check the data from the backup time, "
                    + "and start one test process.");
        } catch (OperationException | RuntimeException e) {
            handleFailure(e);
            throw e;
        }
    }

    /* ******************************************************************** */
    /*  The steps                                                           */
    /* ******************************************************************** */

    /**
     * Step 0: the backup used for the secondary storage. If the backup asked is complete, it is used. Else it is the last complete backup before it.
     */
    private void step0Identification(List<BackupCompleteness.Detail> allBackups) throws OperationException {
        operationLog.info(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, "Check if the backup " + backupId + " is complete");
        boolean complete = allBackups.stream().anyMatch(d -> d.backupId() == backupId && d.complete());
        if (complete) {
            operationLog.info(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, "The backup " + backupId + " is complete: it is used for the secondary storage and Zeebe");
            return;
        }
        operationLog.info(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, "The backup " + backupId + " is not complete: searching the last complete backup before it");
        java.util.Optional<BackupCompleteness.Detail> previous = allBackups.stream()
                .filter(d -> d.complete() && d.backupId() < backupId)
                .max(java.util.Comparator.comparingLong(BackupCompleteness.Detail::backupId));
        if (previous.isEmpty()) {
            throw fail(400, "No complete backup before " + backupId,
                    "The backup " + backupId + " is not complete, and no complete backup exists before it: the secondary storage can't be restored.");
        }
        secondaryBackupId = previous.get().backupId();
        operationLog.info(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, "The complete backup " + secondaryBackupId
                + " is used for the secondary storage (check, dry run and restore); Zeebe is restored with the backup " + backupId);
    }

    /**
     * Step 1: the REST API of the cluster answers
     */
    private void step1ValidateCluster() throws OperationException {
        ZeebeRestApi.RestResult topology = rest.getTopology();
        if (!topology.isSuccess()) {
            throw fail(503, "The REST API of the cluster does not answer",
                    "GET " + rest.getBaseUrl() + "/topology answered " + topology.status() + " " + topology.raw()
                            + ". The Restore API exists from Camunda 8.10 (/v2/mode, /v2/restore). "
                            + "Check blueberry.zeebeRestUrl (or camunda.client.zeebe.restAddress) and the credentials.");
        }
        operationLog.info(BackupConnectInt.COMPONENT.ZEEBE, "The REST API answers: " + rest.getBaseUrl());
    }

    /**
     * Step 1: the Zeebe backup exists and is COMPLETED
     */
    private void step1ValidateZeebeBackup() throws OperationException {
        ZeebeRestApi.RestResult backup = rest.getRuntimeBackup(backupId);
        if (!backup.isSuccess() || backup.body() == null) {
            throw fail(404, "Zeebe backup not found", "GET " + rest.getBaseUrl() + "/backups/runtime/" + backupId
                    + " answered " + backup.status() + " " + backup.raw());
        }
        String backupState = backup.body().path("state").asText();
        if (!"COMPLETED".equalsIgnoreCase(backupState)) {
            throw fail(400, "Zeebe backup not complete", "The Zeebe backup " + backupId + " is " + backupState + ", not Completed."
                    + (backup.body().path("failureReason").isTextual() ? " " + backup.body().path("failureReason").asText() : ""));
        }
        operationLog.info(BackupConnectInt.COMPONENT.ZEEBE, "The Zeebe backup " + backupId + " is Complete and can be used");
    }

    /**
     * Step 1: the secondary storage of the cluster
     */
    private void step1ResolveSecondaryStorage(boolean restoreSecondaryStorage) {
        secondaryStorage = secondaryStorageFactory.getSecondaryStorage();
        if (secondaryStorage == null && !restoreSecondaryStorage) {
            operationLog.info(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, "The secondary storage is not detected: it is not restored by Blueberry");
        }
    }

    /**
     * Step 1: the secondary storage is known, can be restored, and has the backup
     */
    private void step1ValidateSecondaryBackup(boolean identifySecondaryBackup, OrchestrationParameter.BackupMode backupMode) throws OperationException {
        if (secondaryStorage == null) {
            throw fail(400, "Secondary storage unknown", "The secondary storage is not detected on the cluster, and blueberry.secondaryStorage is not set "
                    + "(or has no implementation). Supported: " + String.join(", ", secondaryStorageFactory.getSupportedNames()));
        }
        if (!secondaryStorage.supportsRestore()) {
            throw fail(400, "Restore not available", "Blueberry can't restore the secondary storage [" + secondaryStorage.getName() + "].");
        }
        try {
            secondaryStorage.checkRestorable(secondaryBackupId, operationLog);
        } catch (OperationException e) {
            // if we don't ask to identify the secondary backup AND the mode is CONTINOUS, then it's possible to restore if we swith to CONTINOUS
            if (!identifySecondaryBackup && OrchestrationParameter.BackupMode.CONTINUOUS.equals(backupMode)) {
                operationLog.error(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, "The Secondary backupId [" + secondaryBackupId + "] does not exist, but orchestration is CONTINOUS: choose the option 'Search Last Secondary Backup'");
            } else {
                operationLog.error(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, "The Secondary backupId [" + secondaryBackupId + "] does not exist");
            }
            throw e;
        }
        operationLog.info(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, "The backup " + secondaryBackupId + " exists in the secondary storage ["
                + secondaryStorage.getName() + "]");
    }

    /**
     * Step 1: the index templates exist (Elasticsearch / OpenSearch: the secondary storage; Optimize: its templates and the ones of the Zeebe
     * records). Blueberry does not create them: Camunda does when it starts on an empty datastore.
     */
    private void step1ValidateTemplates(boolean secondaryIsElastic) throws OperationException {
        if (secondaryIsElastic) {
            secondaryStorage.checkTemplates(operationLog);
        }
        if (optimizeUsed) {
            optimizeConnect.checkTemplates(operationLog);
        }
        if (!secondaryIsElastic && !optimizeUsed) {
            operationLog.info(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, "The secondary storage is not Elasticsearch / OpenSearch and Optimize is not used: no index template to check");
        }
    }

    /**
     * Step 1: Optimize is in the cluster: the backup has its snapshots and the ones of the Zeebe records
     */
    private void step1ValidateOptimizeBackup() throws OperationException {
        optimizeConnect.checkRestorable(secondaryBackupId, operationLog);
    }

    /**
     * Step 2: stop Optimize, if it is in the cluster
     */
    private void step2StopOptimize() throws OperationException {
        if (!optimizeUsed) {
            operationLog.info(optimizeConnect.getComponent(), "Optimize is not in the cluster: nothing to stop");
        } else {
            // The prefix of its indices is read now, while it answers: it is needed by the step 4
            operationLog.info(optimizeConnect.getComponent(), "Prefix of the indices of Optimize: [" + optimizeConnect.getIndexPrefix() + "]");
            optimizeReplicas = optimizeConnect.stop(operationLog);
        }
    }

    /**
     * Step 3: PATCH /v2/mode?mode=RECOVERING, and wait until all the partitions are recovering
     */
    private void step3EnterRecoveryMode() throws OperationException {
        ZeebeRestApi.RestResult mode = rest.changeMode(MODE_RECOVERING);
        if (!mode.isSuccess()) {
            throw fail(mode.status(), "Can't enter the recovery mode",
                    "PATCH " + rest.getBaseUrl() + "/mode?mode=RECOVERING answered " + mode.status() + " " + mode.raw());
        }
        long recoveryChangeId = changeId(mode);
        operationLog.info(BackupConnectInt.COMPONENT.ZEEBE, "Recovery mode requested, change " + recoveryChangeId);
        // A restore sent before every broker is in recovery mode is refused (409): wait for it
        waitUntil("the recovery mode of all the partitions", () -> {
            ZeebeRestApi.RestResult recoveryTopology = rest.getTopology();
            return (recoveryTopology.isSuccess() && allPartitionsRecovering(recoveryTopology.body())) || changeApplied(recoveryChangeId);
        });
        operationLog.info(BackupConnectInt.COMPONENT.ZEEBE, "The cluster is in recovery mode");
    }

    /**
     * Step 4: restore the snapshots of Optimize and of the Zeebe records, after their indices are deleted
     */
    private void step4RestoreOptimize(boolean secondaryIsElastic) throws OperationException {
        if (secondaryIsElastic) {
            // Elasticsearch: nothing is deleted before the restore of Zeebe is known to be possible. (A database is restored before the dry run:
            // the restore of Zeebe reads the exporter position in it)
            dryRunRestoreZeebe(". Nothing is restored.");
            dryRunDone = true;
        }
        // From here the indices are replaced: the platform is not consistent until Zeebe is restored too
        consistent = false;
        optimizeConnect.restore(secondaryBackupId, operationLog);
    }

    /**
     * Step 5: restore the secondary storage
     */
    private void step5RestoreSecondaryStorage() throws OperationException {
        if (!secondaryStorage.isDatabase() && !dryRunDone) {
            // Elasticsearch: nothing is deleted before the restore of Zeebe is known to be possible
            dryRunRestoreZeebe(". Nothing is restored.");
        }
        // From here the data is replaced: the platform is not consistent until Zeebe is restored too
        consistent = false;
        secondaryStorage.restore(secondaryBackupId, operationLog);
    }

    /**
     * Dry run of the restore of Zeebe: POST /v2/restore?dryRun=true
     *
     * @param refusedSuffix added to the error when the restore is refused
     */
    private void dryRunRestoreZeebe(String refusedSuffix) throws OperationException {
        ZeebeRestApi.RestResult dryRun = rest.restore(List.of(secondaryBackupId), true);
        if (!dryRun.isSuccess()) {
            throw fail(dryRun.status() == 0 ? 500 : dryRun.status(), "The restore of Zeebe is refused",
                    "POST " + rest.getBaseUrl() + "/restore?dryRun=true answered " + dryRun.status() + " " + dryRun.raw() + refusedSuffix);
        }
        operationLog.info(BackupConnectInt.COMPONENT.ZEEBE, "Dry run of the restore of Zeebe: accepted (" + dryRun.status() + ")");
    }

    /**
     * Step 6: POST /v2/restore, then wait with GET /v2/restore until it is finished
     */
    private void step6RestoreZeebe() throws OperationException {
        zeebeRestoreStarted = true;
        ZeebeRestApi.RestResult restore = rest.restore(List.of(backupId), false);
        if (!restore.isSuccess()) {
            throw fail(restore.status() == 0 ? 500 : restore.status(), "The restore of Zeebe is refused",
                    "POST " + rest.getBaseUrl() + "/restore answered " + restore.status() + " " + restore.raw());
        }
        long restoreChangeId = changeId(restore);
        operationLog.info(BackupConnectInt.COMPONENT.ZEEBE, "Restore of Zeebe started, change " + restoreChangeId);

        long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
        String lastStatus = "";
        while (!zeebeRestoreFinished) {
            if (System.currentTimeMillis() >= deadline) {
                throw fail(504, "The restore of Zeebe is too long", "The restore is not finished after " + timeoutSeconds
                        + " seconds (blueberry.restore.zeebeRestoreTimeoutSeconds). Last status: " + lastStatus);
            }
            ZeebeRestApi.RestResult status = rest.getRestoreStatus();
            if (status.status() == 404) {
                // The API gives no status when the restore is finished
                operationLog.info(BackupConnectInt.COMPONENT.ZEEBE, "Restore of Zeebe finished (GET /restore: 404)"
                        + (changeApplied(restoreChangeId) ? ", change " + restoreChangeId + " applied" : ""));
                zeebeRestoreFinished = true;
            } else if (status.isSuccess() && status.body() != null) {
                String state = text(status.body(), "status", "state");
                if (!state.equals(lastStatus)) {
                    operationLog.info(BackupConnectInt.COMPONENT.ZEEBE, "Restore of Zeebe: " + state);
                    lastStatus = state;
                }
                if ("COMPLETED".equalsIgnoreCase(state)) {
                    zeebeRestoreFinished = true;
                } else if ("FAILED".equalsIgnoreCase(state) || "CANCELLED".equalsIgnoreCase(state)) {
                    throw fail(500, "The restore of Zeebe is " + state, "GET " + rest.getBaseUrl() + "/restore: " + status.raw()
                            + ". Fix the cause (the partitions try again by themselves). If the backup is wrong: DELETE "
                            + "{management}/actuator/cluster/changes/" + restoreChangeId + ", then start the restore again. "
                            + "Do not switch the cluster to PROCESSING after a partial restore.");
                }
            }
            if (!zeebeRestoreFinished) {
                sleep();
            }
        }
        // The secondary storage and Zeebe hold the data of the backup: the platform is consistent again
        consistent = true;
    }

    /**
     * Step 6: wait until the cluster leaves the recovery mode (it does it itself)
     */
    private void step7WaitProcessing() throws OperationException {
        waitUntil("the end of the recovery mode", () -> {
            ZeebeRestApi.RestResult processingTopology = rest.getTopology();
            return processingTopology.isSuccess() && processingTopology.body() != null && !anyPartitionRecovering(processingTopology.body());
        });
        operationLog.info(BackupConnectInt.COMPONENT.ZEEBE, "The cluster left the recovery mode: " + rest.getBaseUrl() + "/topology");
    }

    /**
     * Step 7: start Optimize again, with the replicas it had before the step 2
     */
    private void step8RestartOptimize() throws OperationException {
        optimizeConnect.start(optimizeReplicas, operationLog);
        optimizeStarted = true;
    }

    /**
     * The restore failed: the log says what is the state of the platform, and what was done to keep it consistent
     */
    private void handleFailure(Exception e) {
        this.jobStatus = JOBSTATUS.FAILED;
        operationLog.error(null, e.getMessage());

        if (consistent) {
            // Nothing was changed, or the data is restored: Optimize is started again
            if (optimizeReplicas > 0 && !optimizeStarted) {
                try {
                    optimizeConnect.start(optimizeReplicas, operationLog);
                } catch (OperationException startException) {
                    operationLog.error(optimizeConnect.getComponent(), "Optimize could not be started again: " + startException.getMessage());
                }
            }
            if (zeebeRestoreFinished) {
                operationLog.warning(null, "The platform is consistent: the data of the backup " + backupId + " is restored. "
                        + "The cluster did not finish to start (see the error above): check the cluster, and start Optimize if it is stopped.");
            } else if (!recoveryModeRequested) {
                operationLog.warning(null, "Nothing was changed: the platform is consistent.");
            } else {
                ZeebeRestApi.RestResult back = rest.changeMode(MODE_PROCESSING);
                if (back.isSuccess()) {
                    operationLog.warning(BackupConnectInt.COMPONENT.ZEEBE, "Nothing was changed: the platform is consistent, the cluster is back in PROCESSING mode.");
                } else {
                    operationLog.error(BackupConnectInt.COMPONENT.ZEEBE, "Nothing was changed, and the data is consistent, but the cluster is still in recovery mode "
                            + "and could not be switched back: PATCH " + rest.getBaseUrl() + "/mode?mode=PROCESSING answered " + back.status() + " " + back.raw());
                }
            }
        } else {
            // Not consistent: Optimize is not started, the cluster is not switched back. This is the last message of the log
            String where = zeebeRestoreStarted
                    ? "The secondary storage holds the data of the backup " + backupId + ", but the restore of Zeebe did not end: Zeebe holds a mix of its current data and of the backup."
                    : "The secondary storage or Optimize was being replaced by the backup " + backupId + ": its indices are deleted or partly restored, and Zeebe still holds its current data.";
            operationLog.error(null, "THE PLATFORM IS NOT CONSISTENT. " + where
                    + " The cluster stays in recovery mode and Optimize stays stopped: do not start them. "
                    + "Fix the cause, then start the restore again (it deletes and restores again).");
        }
    }

    private void waitUntil(String what, Condition condition) throws OperationException {
        long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
        while (System.currentTimeMillis() < deadline) {
            if (condition.isTrue()) {
                return;
            }
            sleep();
        }
        throw fail(504, "Timeout", "Waiting for " + what + ": not reached after " + timeoutSeconds + " seconds.");
    }

    private void sleep() throws OperationException {
        try {
            Thread.sleep(pollMillis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw fail(500, "Restore interrupted", "The restore was interrupted while it was waiting.");
        }
    }

    /**
     * The change is applied when the management API of Zeebe says that the last change is this one, and no change is pending.
     */
    private boolean changeApplied(long changeId) {
        if (changeId < 0) {
            return false;
        }
        ZeebeRestApi.RestResult changes = rest.getClusterChanges();
        if (!changes.isSuccess() || changes.body() == null) {
            return false;
        }
        JsonNode pending = changes.body().path("pendingChange");
        boolean noPending = pending.isMissingNode() || pending.isNull();
        return noPending && changes.body().path("lastChange").path("id").asLong(-2) == changeId;
    }

    public enum JOBSTATUS {PLANNED, INPROGRESS, TERMINATED, FAILED}

    @FunctionalInterface
    private interface Condition {
        boolean isTrue();
    }
}
