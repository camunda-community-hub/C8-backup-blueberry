package io.camunda.blueberry.api;

import io.camunda.blueberry.connect.BackupInfo;
import io.camunda.blueberry.exception.OperationException;
import io.camunda.blueberry.operation.backup.BackupManager;
import io.camunda.blueberry.scheduler.SchedulerBackup;
import io.camunda.blueberry.scheduler.SchedulerMessage;
import io.camunda.blueberry.scheduler.SchedulerPurge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Controller for the Scheduler API
 */
@RestController
@RequestMapping("blueberry")
public class SchedulerRestController {
    private final Logger logger = LoggerFactory.getLogger(SchedulerRestController.class);

    private final SchedulerBackup schedulerBackup;
    private final SchedulerPurge schedulerPurge;
    private final BackupManager backupManager;
    private final BackupRestController backupRestController;

    public SchedulerRestController(SchedulerBackup schedulerBackup, SchedulerPurge schedulerPurge, BackupManager backupManager,
                                   BackupRestController backupRestController) {
        this.schedulerBackup = schedulerBackup;
        this.schedulerPurge = schedulerPurge;
        this.backupManager = backupManager;
        this.backupRestController = backupRestController;
    }

    /**
     * The messages of a scheduler, the newest first: [{"time": "2026-12-07 10:05" (in the zone of the caller), "timestampUTC": ..., "message": "..."}]
     */
    private static List<Map<String, Object>> toRows(List<SchedulerMessage.SavedMessage> messages, long offset) {
        List<Map<String, Object>> rows = new java.util.ArrayList<>();
        for (SchedulerMessage.SavedMessage saved : messages) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("time", DateOperation.dateTimeToHumanString(saved.timestampUTC, offset));
            row.put("timestampUTC", saved.timestampUTC);
            row.put("message", saved.message);
            rows.add(row);
        }
        return rows;
    }

    /**
     * The state of the two schedulers, the backup one and the purge one.
     *
     * @param timezoneOffset the offset of the caller in minutes, as JavaScript getTimezoneOffset() (optional, default 0): the dates "...Human" are given in this zone
     * @return {"backup": {status (disabled, started, in progress), cron, timezone, nextExecutionUTC, nextExecution, tag, lastBackupId, lastBackupStatus (INPROGRESS, COMPLETED, FAILED), lastExecutionMessage [{time, timestampUTC, message}],
     * cluster {backupmode, scheduler: {name, value, origine (ACTUATOR: the cluster, CONFIG), parameter, command}}},
     * "configuration": {the parameter of each value, null when calculated}},
     * "purge": {status, retention, keepPartialBackupConsistent, oldestBackupId, oldestBackupTimeUTC, oldestBackupTime, lastExecutionMessage [{time, timestampUTC, message}],
     * cluster {retention: {name, value, origine, parameter, command}}}}
     */
    @GetMapping(value = "/api/scheduler/status", produces = "application/json")
    public Object status(@RequestParam(name = "timezoneoffset", required = false) Integer timezoneOffset) {
        long offset = timezoneOffset == null ? 0 : timezoneOffset;
        logger.debug("Rest [/api/scheduler/status]");
        List<BackupInfo> listBackups;
        try {
            listBackups = backupManager.getListBackups().listBackups;
        } catch (OperationException e) {
            return e.getRecord();
        }

        Map<String, Object> backup = new LinkedHashMap<>();
        backup.put("status", schedulerBackup.getStatus());
        backup.put("cron", schedulerBackup.getCron());
        backup.put("timezone", schedulerBackup.getTimezone());
        Long next = schedulerBackup.getNextExecutionUTC(listBackups);
        LocalDateTime nextUTC = next == null ? null : LocalDateTime.ofInstant(Instant.ofEpochMilli(next), ZoneOffset.UTC);
        backup.put("nextExecutionUTC", nextUTC);
        backup.put("nextExecution", DateOperation.dateTimeToHumanString(nextUTC, offset));
        backup.put("tag", schedulerBackup.getTag());
        backup.put("lastBackupId", schedulerBackup.getLastBackupId());
        backup.put("lastBackupStatus", schedulerBackup.getLastBackupStatus());
        backup.put("lastExecutionMessage", toRows(schedulerBackup.getLastExecutionMessage(), offset));
        // The backup configuration of the cluster, as the Backup page gets it (no reload of the cluster): the same call serves both cards
        Map<String, Object> clusterParameters = backupRestController.currentBackupParameter(false);
        Map<String, Object> backupCluster = new LinkedHashMap<>();
        backupCluster.put("backupmode", clusterParameters.get("backupmode"));
        backupCluster.put("scheduler", clusterParameters.get("scheduler"));
        backup.put("cluster", backupCluster);
        // for each value, the parameter of the configuration which gives it (null: calculated, no parameter)
        Map<String, Object> backupConfiguration = new LinkedHashMap<>();
        backupConfiguration.put("status", "blueberry.scheduler.backup.enabled");
        backupConfiguration.put("cron", "blueberry.scheduler.backup.cron");
        backupConfiguration.put("timezone", "blueberry.scheduler.backup.timezone");
        backupConfiguration.put("nextExecution", "blueberry.scheduler.backup.cron");
        backupConfiguration.put("tag", "blueberry.scheduler.backup.tag");
        backupConfiguration.put("lastBackupId", null);
        backupConfiguration.put("lastBackupStatus", null);
        backup.put("configuration", backupConfiguration);

        Map<String, Object> purge = new LinkedHashMap<>();
        purge.put("status", schedulerPurge.getStatus());
        purge.put("retention", schedulerPurge.getRetentionLabel());
        purge.put("keepPartialBackupConsistent", schedulerPurge.isKeepPartialBackupConsistent());
        BackupInfo oldest = SchedulerPurge.getOldestBackup(listBackups);
        purge.put("oldestBackupId", oldest == null ? null : oldest.backupId);
        purge.put("oldestBackupTimeUTC", oldest == null ? null : oldest.backupTime);
        purge.put("oldestBackupTime", oldest == null ? null : DateOperation.dateTimeToHumanString(oldest.backupTime, offset));

        Map<String, Object> purgeConfiguration = new LinkedHashMap<>();
        purgeConfiguration.put("status", "blueberry.scheduler.purge.enabled");
        purgeConfiguration.put("retention", schedulerPurge.getRetentionParameter());
        purgeConfiguration.put("keepPartialBackupConsistent", "blueberry.scheduler.purge.keepPartialBackupConsistent");
        purgeConfiguration.put("oldestBackup", null);
        purge.put("configuration", purgeConfiguration);

        purge.put("lastExecutionMessage", toRows(schedulerPurge.getLastExecutionMessage(), offset));
        Map<String, Object> purgeCluster = new LinkedHashMap<>();
        purgeCluster.put("retention", clusterParameters.get("retention"));
        purge.put("cluster", purgeCluster);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("backup", backup);
        result.put("purge", purge);
        return result;
    }
}
