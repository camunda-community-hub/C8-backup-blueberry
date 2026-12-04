package io.camunda.blueberry.operation.purge;


import io.camunda.blueberry.backupname.BackupTagFactory;
import io.camunda.blueberry.connect.BackupConnectInt;
import io.camunda.blueberry.connect.BackupInfo;
import io.camunda.blueberry.connect.OptimizeConnect;
import io.camunda.blueberry.connect.ZeebeConnect;
import io.camunda.blueberry.connect.secondary.SecondaryStorageFactory;
import io.camunda.blueberry.connect.secondary.SecondaryStorageInt;
import io.camunda.blueberry.exception.OperationException;
import io.camunda.blueberry.operation.OperationLog;
import io.camunda.blueberry.operation.backup.BackupManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class PurgeManager {

    /**
     * How the backupId is used
     */
    public enum BACKUPSCOPE {UNIQUE, BEFORE}

    public static final String STATUS_REMOVED = "REMOVED";
    public static final String STATUS_ERROR = "ERROR";

    private static final Logger logger = LoggerFactory.getLogger(PurgeManager.class);

    /**
     * The result of the purge of one backup
     *
     * @param status  REMOVED (deleted, or nothing to delete) or ERROR
     * @param message empty when REMOVED, else why it failed
     */
    public record PurgeResult(String status, String message) {
    }

    private final BackupManager backupManager;
    private final ZeebeConnect zeebeConnect;
    private final SecondaryStorageFactory secondaryStorageFactory;
    private final OptimizeConnect optimizeConnect;
    // the tag of a deleted backup is removed too. Optional
    @Autowired(required = false)
    private BackupTagFactory backupTagFactory;

    public PurgeManager(BackupManager backupManager, ZeebeConnect zeebeConnect, SecondaryStorageFactory secondaryStorageFactory,
                        OptimizeConnect optimizeConnect) {
        this.backupManager = backupManager;
        this.zeebeConnect = zeebeConnect;
        this.secondaryStorageFactory = secondaryStorageFactory;
        this.optimizeConnect = optimizeConnect;
    }

    /**
     * Delete the backups. DESTRUCTIVE. For each backup, the components are asked one after the other: Zeebe, the secondary storage, Optimize.
     * A component which does not have the backup is not an error. A component which fails does not stop the others: the backup is then ERROR,
     * with the messages of the components that failed.
     *
     * @param backupIds the backups to delete
     * @return for each backup, REMOVED or ERROR (and the message)
     */
    public Map<Long, PurgeResult> purge(List<Long> backupIds) {
        Map<Long, PurgeResult> results = new LinkedHashMap<>();
        OperationLog operationLog = new OperationLog();
        for (Long backupId : backupIds) {
            if (backupId == null || results.containsKey(backupId)) {
                continue;
            }
            List<String> errors = new ArrayList<>();
            List<BackupConnectInt> components = new ArrayList<>();
            components.add(zeebeConnect);
            SecondaryStorageInt secondaryStorage = secondaryStorageFactory.getSecondaryStorage();
            if (secondaryStorage != null) {
                components.add(secondaryStorage);
            }
            if (optimizeConnect != null) {
                components.add(optimizeConnect);
            }
            for (BackupConnectInt component : components) {
                try {
                    component.deleteBackup(backupId, operationLog);
                } catch (OperationException e) {
                    logger.error("Purge backup {}: {} failed: {}", backupId, component.getComponent(), e.getMessage());
                    errors.add(component.getComponent() + ": " + e.getError() + (e.getMessage() == null ? "" : " - " + e.getMessage()));
                } catch (RuntimeException e) {
                    logger.error("Purge backup {}: {} failed", backupId, component.getComponent(), e);
                    errors.add(component.getComponent() + ": " + e.getMessage());
                }
            }
            if (errors.isEmpty()) {
                results.put(backupId, new PurgeResult(STATUS_REMOVED, ""));
                if (backupTagFactory != null && !backupTagFactory.getTag(backupId).isEmpty()) {
                    backupTagFactory.setTag(backupId, "");
                }
            } else {
                results.put(backupId, new PurgeResult(STATUS_ERROR, String.join(" | ", errors)));
            }
        }
        return results;
    }

    /**
     * Estimate which backups will be purged, from the list of the backups. Nothing is deleted.
     * A backup is in the scope when it is selected by the backupId, or by the date.
     *
     * @param backupId    the backup, null if the purge is not selected by an id
     * @param backupDate  the backups up to this date (UTC), included. Null if the purge is not selected by a date
     * @param backupScope UNIQUE: only the backupId. BEFORE: all the backups up to the backupId, included. Null is UNIQUE
     */
    public PurgeOperation getScope(Long backupId, LocalDateTime backupDate, BACKUPSCOPE backupScope) throws OperationException {
        List<BackupInfo> allBackups = backupManager.getListBackups().listBackups;
        return computeScope(allBackups, backupId, backupDate, backupScope);
    }

    /**
     * The calculation of the scope, on a list of backups
     */
    static PurgeOperation computeScope(List<BackupInfo> allBackups, Long backupId, LocalDateTime backupDate, BACKUPSCOPE backupScope) {
        BACKUPSCOPE scope = backupScope == null ? BACKUPSCOPE.UNIQUE : backupScope;
        PurgeOperation purgeOperation = new PurgeOperation();
        for (BackupInfo backup : allBackups) {
            boolean byId = backupId != null
                    && (scope == BACKUPSCOPE.UNIQUE ? backup.backupId == backupId : backup.backupId <= backupId);
            boolean byDate = backupDate != null && backup.backupTime != null && !backup.backupTime.isAfter(backupDate);
            if (byId || byDate) {
                purgeOperation.backups.add(backup);
            }
        }
        purgeOperation.numberOfBackup = purgeOperation.backups.size();
        return purgeOperation;
    }
}
