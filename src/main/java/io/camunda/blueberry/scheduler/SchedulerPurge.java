package io.camunda.blueberry.scheduler;

import io.camunda.blueberry.connect.BackupInfo;
import io.camunda.blueberry.exception.OperationException;
import io.camunda.blueberry.operation.backup.BackupJob;
import io.camunda.blueberry.operation.backup.BackupManager;
import io.camunda.blueberry.operation.purge.PurgeManager;
import io.camunda.blueberry.operation.purge.PurgeOperation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Delete the backups older than the retention (blueberry.scheduler.purge.delayRetentionPeriod, an ISO-8601 period such as PT1H or P7D; or delayRetentionDays).
 * Nothing runs when blueberry.scheduler.purge.enabled is not true: this is destructive.
 */
@Component
public class SchedulerPurge {

    private static final Logger logger = LoggerFactory.getLogger(SchedulerPurge.class);
    public static final String SCHEDULER_PURGE = "SchedulerPurge";

    private final BackupManager backupManager;
    private final PurgeManager purgeManager;
    private final SchedulerMessage schedulerMessage;

    @Value("${blueberry.scheduler.purge.enabled:false}")
    private boolean enabled;

    // The retention, an ISO-8601 period: PT1H, P7D... It has priority over delayRetentionDays
    @Value("${blueberry.scheduler.purge.delayRetentionPeriod:}")
    private String delayRetentionPeriod;

    // The retention in days (older parameter), used when delayRetentionPeriod is not set
    @Value("${blueberry.scheduler.purge.delayRetentionDays:-1}")
    private int delayRetentionDays;

    /**
     * If true, the backups which are kept stay restorable: a PARTIAL backup is never kept without the COMPLETE backup it starts from
     */
    @Value("${blueberry.scheduler.purge.keepPartialBackupConsistent:true}")
    boolean keepPartialBackupConsistent = true;

    // true while the scheduler deletes backups
    private volatile boolean running = false;

    public SchedulerPurge(BackupManager backupManager, PurgeManager purgeManager, SchedulerMessage schedulerMessage) {
        this.backupManager = backupManager;
        this.purgeManager = purgeManager;
        this.schedulerMessage = schedulerMessage;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /**
     * The retention: delayRetentionPeriod, else delayRetentionDays. Null when none is set, or when it is not valid or not above 0
     */
    public Duration getRetention() {
        Duration retention = null;
        if (delayRetentionPeriod != null && !delayRetentionPeriod.isBlank()) {
            try {
                retention = Duration.parse(delayRetentionPeriod.trim());
            } catch (java.time.format.DateTimeParseException e) {
                logger.error("Scheduler purge: blueberry.scheduler.purge.delayRetentionPeriod [{}] is not an ISO-8601 period (PT1H, P7D)", delayRetentionPeriod);
                return null;
            }
        } else if (delayRetentionDays > 0) {
            retention = Duration.ofDays(delayRetentionDays);
        }
        return retention == null || retention.isZero() || retention.isNegative() ? null : retention;
    }

    /**
     * The retention as it is written in the configuration: the period, else the number of days. Empty when none
     */
    public String getRetentionLabel() {
        if (delayRetentionPeriod != null && !delayRetentionPeriod.isBlank()) {
            return delayRetentionPeriod.trim();
        }
        return delayRetentionDays > 0 ? delayRetentionDays + " day(s)" : "";
    }

    /**
     * The parameter which gives the retention
     */
    public String getRetentionParameter() {
        return delayRetentionPeriod != null && !delayRetentionPeriod.isBlank()
                ? "blueberry.scheduler.purge.delayRetentionPeriod" : "blueberry.scheduler.purge.delayRetentionDays";
    }

    public boolean isKeepPartialBackupConsistent() {
        return keepPartialBackupConsistent;
    }

    /**
     * disabled, in progress (the scheduler is deleting backups), or started
     */
    public String getStatus() {
        if (!enabled) {
            return "disabled";
        }
        return running ? "in progress" : "started";
    }

    /**
     * The oldest backup of the list (by its time), null when the list is empty
     */
    public static BackupInfo getOldestBackup(List<BackupInfo> listBackups) {
        return listBackups.stream().filter(b -> b.backupTime != null).min(Comparator.comparing(b -> b.backupTime)).orElse(null);
    }

    /**
     * Run every hour (the first time 30 seconds after the start, for the tests). fixedDelay: a run never starts before the previous one is finished
     */
    @Scheduled(fixedDelay = 30000, initialDelay = 30000)
    public void hearth() {
        if (!enabled) {
            return;
        }
        String message="";
        Duration retention = getRetention();
        if (retention == null) {
            message+="No retention period specified";
            schedulerMessage.addMessage(SCHEDULER_PURGE, message);
            logger.warn("Scheduler purge: blueberry.scheduler.purge.delayRetentionPeriod (or delayRetentionDays) must be set above 0, nothing is purged");
            return;
        }
        // a backup is running: nothing to do, stop here (no access to the list of backups)
        BackupJob job = backupManager.getBackupJob();
        if (job != null && job.getJobStatus() == BackupJob.JOBSTATUS.INPROGRESS) {
            logger.debug("Scheduler purge: backup [{}] in progress, skip", job.getBackupId());
            message+="Backup in progress, skip the purge";
            schedulerMessage.addMessage(SCHEDULER_PURGE, message);
            return;
        }
        try {
            BackupManager.ListBackupResult list = backupManager.getListBackups();
            if (!list.listErrors.isEmpty()) {
                // the list may be incomplete: do not decide to delete on it
                logger.warn("Scheduler purge: the list of backups has errors, nothing is purged");
                message+="Error during get list backups : "+list.listErrors.stream().map(OperationException::getMessage).collect(Collectors.joining(", "));
                schedulerMessage.addMessage(SCHEDULER_PURGE, message);
                return;
            }
            // get the retention period: the backups older than this time may be deleted
            LocalDateTime limit = LocalDateTime.now(ZoneOffset.UTC).minus(retention);
            PurgePlan plan = computePurgePlan(list.listBackups, limit, keepPartialBackupConsistent);
            List<Long> toDelete = plan.toDelete();
            if (toDelete.isEmpty()) {
                // nothing older than the limit, or the candidates are kept to keep the partial backups consistent (the plan says why)
                message += plan.message().isEmpty() ? "No backups older than " + limit + " UTC" : plan.message();
                schedulerMessage.addMessage(SCHEDULER_PURGE, message);
                return;
            }
            if (!plan.message().isEmpty()) {
                message += plan.message() + " ";
            }
            // last safety net: the same check as the page (nothing is deleted if it complains)
            List<BackupInfo> scope = list.listBackups.stream().filter(b -> toDelete.contains(b.backupId)).toList();
            PurgeOperation.Message messagePurge = PurgeManager.checkScope(list.listBackups, scope);
            if (messagePurge != null) {
                logger.info("Scheduler purge: {}: {} - nothing is purged", messagePurge.level(), messagePurge.content());
                message+="No backups to purge according the scope policy: "+ messagePurge.content();
                schedulerMessage.addMessage(SCHEDULER_PURGE, message);

                return;
            }
            logger.info("Scheduler purge: retention {}, delete backups {}", retention, toDelete);
            running = true;
            try {
                message += "Retention " + retention + ": purge the backups older than " + limit + " UTC: "
                        + toDelete.stream().map(String::valueOf).collect(Collectors.joining(", ")) + ". ";
                Map<Long, PurgeManager.PurgeResult> results = purgeManager.purge(toDelete);
                int removed = 0;
                int inError = 0;
                // a loop, not a lambda: message is modified
                for (Map.Entry<Long, PurgeManager.PurgeResult> entry : results.entrySet()) {
                    PurgeManager.PurgeResult result = entry.getValue();
                    if (PurgeManager.STATUS_ERROR.equals(result.status())) {
                        inError++;
                        message += "Backup " + entry.getKey() + " purge error: " + result.message() + ". ";
                        logger.error("Scheduler purge: backup [{}] failed: {}", entry.getKey(), result.message());
                    } else {
                        removed++;
                    }
                }
                message += removed + " backup(s) removed, " + inError + " in error.";
                schedulerMessage.addMessage(SCHEDULER_PURGE, message);

            } finally {
                running = false;
            }
        } catch (OperationException e) {
            logger.error("Scheduler purge: error {}", e.getMessage());
        } catch (Exception e) {
            logger.error("Scheduler purge: error", e);
        }
    }

    public List<SchedulerMessage.SavedMessage> getLastExecutionMessage() {
        return schedulerMessage.getMessages(SCHEDULER_PURGE);
    }

    /**
     * The backups to delete, and why some candidates are kept
     *
     * @param toDelete the ids to delete, oldest first
     * @param message  empty when every candidate is deleted, else why some candidates are kept
     */
    record PurgePlan(List<Long> toDelete, String message) {
    }

    /**
     * The backups to delete: all the backups older than the limit (included), then, when keepPartialBackupConsistent:
     * - if the oldest backup kept is PARTIAL, it starts from a COMPLETE backup: this one, and the partial ones between, are kept too
     * - at least one COMPLETE backup is kept, else the cluster can't be restored
     *
     * @return the ids to delete, oldest first
     */
    static List<Long> computeBackupsToDelete(List<BackupInfo> allBackups, LocalDateTime limit, boolean keepPartialBackupConsistent) {
        return computePurgePlan(allBackups, limit, keepPartialBackupConsistent).toDelete();
    }

    /**
     * The same as computeBackupsToDelete, with the explanation when a candidate (a backup older than the limit) is kept
     */
    static PurgePlan computePurgePlan(List<BackupInfo> allBackups, LocalDateTime limit, boolean keepPartialBackupConsistent) {
        List<BackupInfo> sorted = new ArrayList<>(allBackups);
        sorted.sort(Comparator.comparingLong(b -> b.backupId));
        // the scope, oldest first
        List<BackupInfo> scope = new ArrayList<>(sorted.stream()
                .filter(b -> b.backupTime != null && !b.backupTime.isAfter(limit))
                .toList());
        StringBuilder message = new StringBuilder();
        if (keepPartialBackupConsistent && !scope.isEmpty()) {
            Set<Long> inScope = new HashSet<>();
            scope.forEach(b -> inScope.add(b.backupId));
            // the oldest backup kept
            BackupInfo oldestKept = sorted.stream().filter(b -> !inScope.contains(b.backupId)).findFirst().orElse(null);
            if (oldestKept != null && oldestKept.status == BackupInfo.Status.PARTIALBACKUP) {
                // keep the backups before it, back to the COMPLETE one included
                List<Long> kept = new ArrayList<>();
                BackupInfo complete = null;
                while (!scope.isEmpty()) {
                    BackupInfo last = scope.remove(scope.size() - 1);
                    kept.add(0, last.backupId);
                    if (last.status == BackupInfo.Status.COMPLETED) {
                        complete = last;
                        break;
                    }
                }
                message.append("Backup ID ").append(kept).append(" are candidates, but they cannot be purged: the backup ").append(oldestKept.backupId)
                        .append(" is not a candidate and is PARTIAL, it is in the series from the last complete backup ")
                        .append(complete == null ? "(none among the candidates)" : complete.backupId)
                        .append(", and a partial backup is restored from its complete backup. ");
            }
            // at least one COMPLETE kept: if all the complete backups are in the scope, keep the newest one and the backups after it
            Set<Long> deleted = new HashSet<>();
            scope.forEach(b -> deleted.add(b.backupId));
            boolean completeKept = sorted.stream().anyMatch(b -> b.status == BackupInfo.Status.COMPLETED && !deleted.contains(b.backupId));
            if (!completeKept && !scope.isEmpty()) {
                List<Long> kept = new ArrayList<>();
                BackupInfo complete = null;
                while (!scope.isEmpty()) {
                    BackupInfo last = scope.remove(scope.size() - 1);
                    kept.add(0, last.backupId);
                    if (last.status == BackupInfo.Status.COMPLETED) {
                        complete = last;
                        break;
                    }
                }
                if (complete != null) {
                    message.append("Backup ID ").append(kept).append(" are candidates, but they cannot be purged: the last complete backup ")
                            .append(complete.backupId).append(" must be kept to be able to restore, with the partial backups of its series after it. ");
                }
            }
        }
        return new PurgePlan(scope.stream().map(b -> b.backupId).toList(), message.toString().trim());
    }
}
