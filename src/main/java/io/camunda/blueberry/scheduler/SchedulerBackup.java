package io.camunda.blueberry.scheduler;

import io.camunda.blueberry.connect.BackupInfo;
import io.camunda.blueberry.exception.OperationException;
import io.camunda.blueberry.operation.OperationLog;
import io.camunda.blueberry.operation.backup.BackupJob;
import io.camunda.blueberry.operation.backup.BackupManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Start a backup according to a cron (blueberry.scheduler.backup.cron, read in blueberry.scheduler.backup.timezone).
 * Nothing runs when blueberry.scheduler.backup.enabled is not true.
 */
@Component
public class SchedulerBackup {

    public static final String SCHEDULER_BACKUP = "SchedulerBackup";
    private static final Logger logger = LoggerFactory.getLogger(SchedulerBackup.class);
    private final BackupManager backupManager;
    private final CronToolbox cronToolbox = new CronToolbox();
    private final SchedulerMessage schedulerMessage;
    @Value("${blueberry.scheduler.backup.enabled:false}")
    private boolean enabled;
    @Value("${blueberry.scheduler.backup.cron:}")
    private String cron;
    @Value("${blueberry.scheduler.backup.timezone:UTC}")
    private String timezone;
    // the tag given to the backups started by the scheduler. Empty: no tag
    @Value("${blueberry.scheduler.backup.tag:}")
    private String tag;
    // the last time this scheduler started a backup: the backup is not yet in the list while it is running
    private long lastStartUTC = 0;
    // the backup started by this scheduler the last time: its id and its status are live
    private BackupJob lastStartedJob;
    // the message "the backup is due", completed with the end of the backup
    private SchedulerMessage.SavedMessage lastDueMessage;

    // the first heartbeat writes its message, whatever it is
    private boolean firstMessageWritten = false;

    // the last error written, not repeated while it is the same
    private String lastErrorMessage;

    // the backup whose end was already written in the messages
    private BackupJob lastReportedJob;

    public SchedulerBackup(BackupManager backupManager, SchedulerMessage schedulerMessage) {
        this.backupManager = backupManager;
        this.schedulerMessage = schedulerMessage;
    }

    /**
     * The time of the newest backup of the list, in milliseconds (UTC). 0 when there is no backup
     */
    static long lastBackupTimeUTC(List<BackupInfo> listBackups) {
        long last = 0;
        for (BackupInfo backup : listBackups) {
            if (backup.backupTime != null) {
                last = Math.max(last, backup.backupTime.toInstant(ZoneOffset.UTC).toEpochMilli());
            }
        }
        return last;
    }

    /**
     * What the scheduler did during the last hours, the newest first: the backups started, their end, the errors
     */
    public List<SchedulerMessage.SavedMessage> getLastExecutionMessage() {
        return schedulerMessage.getMessages(SCHEDULER_BACKUP);
    }

    public boolean isEnabled() {
        return enabled && cron != null && !cron.isBlank();
    }

    public String getCron() {
        return cron;
    }

    public String getTag() {
        return tag;
    }

    public String getTimezone() {
        return timezone;
    }

    /**
     * disabled, in progress (a backup is running: the same control as hearth), or started
     */
    public String getStatus() {
        if (!isEnabled()) {
            return "disabled";
        }
        return isBackupInProgress() ? "in progress" : "started";
    }

    private boolean isBackupInProgress() {
        BackupJob job = backupManager.getBackupJob();
        return job != null && job.getJobStatus() == BackupJob.JOBSTATUS.INPROGRESS;
    }

    /**
     * The id of the last backup started by this scheduler, null if it started none since Blueberry runs
     */
    public Long getLastBackupId() {
        return lastStartedJob == null ? null : lastStartedJob.getBackupId();
    }

    /**
     * The status of the last backup started by this scheduler: INPROGRESS until it is finished, then COMPLETED or FAILED (the codes of the Backup page). Null if none
     */
    public String getLastBackupStatus() {
        if (lastStartedJob == null) {
            return null;
        }
        BackupJob.JOBSTATUS status = lastStartedJob.getJobStatus();
        if (status == BackupJob.JOBSTATUS.COMPLETED) {
            return "COMPLETED";
        }
        if (status == BackupJob.JOBSTATUS.FAILED) {
            return "FAILED";
        }
        return "INPROGRESS";
    }

    /**
     * The next execution of the cron, in milliseconds (UTC), after the last backup (the newest of the list, or the last one started here).
     * Null when the scheduler is disabled or the cron is not valid
     */
    public Long getNextExecutionUTC(List<BackupInfo> listBackups) {
        if (!isEnabled()) {
            return null;
        }
        try {
            ZoneId zone = ZoneId.of(timezone == null || timezone.isBlank() ? "UTC" : timezone.trim());
            return cronToolbox.getNextExecution(Math.max(lastStartUTC, lastBackupTimeUTC(listBackups)), cron, zone);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Run every minute: is it time to start a backup?
     */
    @Scheduled(fixedDelay = 60000, initialDelay = 60000)
    public void hearth() {
        if (!enabled || cron == null || cron.isBlank()) {
            return;
        }
        // The messages: the first heartbeat after the start (when the next backup is), then only when a backup is started, or an error.
        // The heartbeats where nothing is to be done are not written
        String message;
        boolean started = false;
        boolean quiet = false;
        try {
            reportEndOfBackup();
            if (isBackupInProgress()) {
                // a backup is running: nothing to do, stop here (no access to the list of backups)
                logger.debug("Scheduler backup: backup in progress, skip");
                message = "Backup " + backupManager.getBackupJob().getBackupId() + " is in progress: nothing to start";
                quiet = true;
            } else {
                ZoneId zone = ZoneId.of(timezone == null || timezone.isBlank() ? "UTC" : timezone.trim());

                // the time of the last backup: the newest one of the list, or the last one started here
                long lastTimeBackupUTC = Math.max(lastStartUTC, lastBackupTimeUTC(backupManager.getListBackups().listBackups));

                // using the Cron tab, calculate the next backup
                long nextTime = cronToolbox.getNextExecution(lastTimeBackupUTC, cron, zone);

                if (nextTime <= System.currentTimeMillis()) {
                    logger.info("Scheduler backup: cron[{}] zone[{}] the backup is due, start it", cron, zone);
                    lastStartUTC = System.currentTimeMillis();
                    BackupManager.BackupParameter parameter = new BackupManager.BackupParameter();
                    parameter.tag = tag == null || tag.isBlank() ? null : tag.trim();
                    backupManager.startBackup(parameter);
                    lastStartedJob = backupManager.getBackupJob();
                    started = true;
                    // the end of the backup (success or errors) is added to this message when the backup is finished
                    message = "The backup is due (cron " + cron + ", " + zone + "): start a backup"
                            + (tag == null || tag.isBlank() ? "" : " with the tag " + tag.trim());
                } else {
                    message = "Nothing to start: the next backup is at "
                            + java.time.Instant.ofEpochMilli(nextTime).atZone(zone).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                            + " (cron " + cron + ", " + zone + ")";
                    quiet = true;
                }
            }
        } catch (IllegalArgumentException e) {
            logger.error("Scheduler backup: the cron [{}] or the timezone [{}] is not valid: {}", cron, timezone, e.getMessage());
            message = "The cron [" + cron + "] or the timezone [" + timezone + "] is not valid: " + e.getMessage();
        } catch (OperationException e) {
            // for example a backup is already in progress
            logger.warn("Scheduler backup: the backup is not started: {}", e.getMessage());
            message = "The backup is not started: " + e.getMessage();
        } catch (Exception e) {
            logger.error("Scheduler backup: error", e);
            message = "Error: " + e.getMessage();
        }
        boolean first = !firstMessageWritten;
        firstMessageWritten = true;
        if (quiet && !first) {
            return;
        }
        // an error repeated at each heartbeat is written once
        if (!started && !quiet && message.equals(lastErrorMessage)) {
            return;
        }
        lastErrorMessage = quiet || started ? null : message;
        SchedulerMessage.SavedMessage saved = schedulerMessage.addMessage(SCHEDULER_BACKUP, message);
        if (started) {
            lastDueMessage = saved;
        }
    }

    /**
     * When the backup started by this scheduler is finished, write how it ended (once)
     */
    private void reportEndOfBackup() {
        BackupJob job = lastStartedJob;
        if (job == null || job == lastReportedJob) {
            return;
        }
        BackupJob.JOBSTATUS status = job.getJobStatus();
        if (status == BackupJob.JOBSTATUS.COMPLETED || status == BackupJob.JOBSTATUS.FAILED) {
            lastReportedJob = job;
            // the errors the backup wrote in its log
            List<String> errors = new java.util.ArrayList<>();
            for (OperationLog.Message logMessage : job.getOperationLog().getMessages()) {
                if (logMessage.type == OperationLog.Type.ERROR) {
                    errors.addAll(logMessage.content);
                }
            }
            String end;
            if (status == BackupJob.JOBSTATUS.COMPLETED && errors.isEmpty()) {
                end = " - backup " + job.getBackupId() + " finished with success";
            } else {
                end = " - backup " + job.getBackupId() + (status == BackupJob.JOBSTATUS.FAILED ? " failed" : " finished")
                        + " with errors: " + (errors.isEmpty() ? "see the log of the backup" : String.join(" / ", errors));
            }
            if (lastDueMessage != null) {
                schedulerMessage.appendToMessage(lastDueMessage, end);
            }
        }
    }
}
