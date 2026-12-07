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
        return getScope(backupId, backupDate, null, backupScope, false);
    }

    /**
     * All the criteria given must match (AND)
     *
     * @param backupDateFrom the backups up to this date, included (optional): same meaning as backupDate, given as a text
     */
    public PurgeOperation getScope(Long backupId, LocalDateTime backupDate, LocalDateTime backupDateFrom, BACKUPSCOPE backupScope) throws OperationException {
        return getScope(backupId, backupDate, backupDateFrom, backupScope, false);
    }

    /**
     * @param keepPartialConsistent true: the scope is extended with the PARTIAL backups which follow it (see extendWithPartials)
     */
    public PurgeOperation getScope(Long backupId, LocalDateTime backupDate, LocalDateTime backupDateFrom, BACKUPSCOPE backupScope,
                                   boolean keepPartialConsistent) throws OperationException {
        List<BackupInfo> allBackups = backupManager.getListBackups().listBackups;
        return computeScope(allBackups, backupId, backupDate, backupDateFrom, backupScope, keepPartialConsistent);
    }

    /**
     * The calculation of the scope, on a list of backups
     */
    static PurgeOperation computeScope(List<BackupInfo> allBackups, Long backupId, LocalDateTime backupDate, BACKUPSCOPE backupScope) {
        return computeScope(allBackups, backupId, backupDate, null, backupScope);
    }

    /**
     * The calculation of the scope: a backup is in the scope when it matches ALL the criteria given (AND). No criterion: empty scope
     */
    static PurgeOperation computeScope(List<BackupInfo> allBackups, Long backupId, LocalDateTime backupDate, LocalDateTime backupDateFrom, BACKUPSCOPE backupScope) {
        return computeScope(allBackups, backupId, backupDate, backupDateFrom, backupScope, false);
    }

    /**
     * To restore from a partial backup, Zeebe starts from the previous complete backup and applies the partial ones one by one. A partial backup
     * is useless when a backup before it is deleted. So: take the last (newest) backup of the scope, and add all the backups after it
     * as long as they are PARTIAL (the sequence stops at the first backup which is not partial). With one backup in the scope, this is
     * this backup and the partial ones after it.
     */
    static void extendWithPartials(List<BackupInfo> allBackups, List<BackupInfo> scope) {
        if (scope.isEmpty()) {
            return;
        }
        long last = scope.stream().mapToLong(b -> b.backupId).max().getAsLong();
        List<BackupInfo> after = new ArrayList<>(allBackups.stream().filter(b -> b.backupId > last).toList());
        after.sort(java.util.Comparator.comparingLong(b -> b.backupId));
        for (BackupInfo backup : after) {
            if (backup.status != BackupInfo.Status.PARTIALBACKUP) {
                break;
            }
            scope.add(backup);
        }
    }

    static PurgeOperation computeScope(List<BackupInfo> allBackups, Long backupId, LocalDateTime backupDate, LocalDateTime backupDateFrom, BACKUPSCOPE backupScope,
                                       boolean keepPartialConsistent) {
        BACKUPSCOPE scope = backupScope == null ? BACKUPSCOPE.UNIQUE : backupScope;
        PurgeOperation purgeOperation = new PurgeOperation();
        for (BackupInfo backup : allBackups) {
            boolean anyCriterion = backupId != null || backupDate != null || backupDateFrom != null;
            boolean byId = backupId == null
                    || (scope == BACKUPSCOPE.UNIQUE ? backup.backupId == backupId : backup.backupId <= backupId);
            boolean byDate = backupDate == null || (backup.backupTime != null && !backup.backupTime.isAfter(backupDate));
            boolean byDateFrom = backupDateFrom == null || (backup.backupTime != null && !backup.backupTime.isAfter(backupDateFrom));
            if (anyCriterion && byId && byDate && byDateFrom) {
                purgeOperation.backups.add(backup);
            }
        }
        if (keepPartialConsistent) {
            extendWithPartials(allBackups, purgeOperation.backups);
        }
        purgeOperation.numberOfBackup = purgeOperation.backups.size();
        purgeOperation.message = checkScope(allBackups, purgeOperation.backups);
        return purgeOperation;
    }

    /**
     * Check the purge of these backups (the selection of the user): the same verification as the scope
     *
     * @return the message, or null when the purge is safe
     */
    public PurgeOperation.Message check(List<Long> backupIds) throws OperationException {
        List<BackupInfo> allBackups = backupManager.getListBackups().listBackups;
        List<BackupInfo> scope = allBackups.stream().filter(b -> backupIds.contains(b.backupId)).toList();
        return checkScope(allBackups, scope);
    }

    public static final String LEVEL_ERROR = "ERROR";
    private static final String MESSAGE_PARTIAL_SEQUENCE = "To restore from a partial backup, Zeebe starts from the previous COMPLETE backup, and then applies all the partial ones one by one. "
            + "If one is deleted in the sequence (backup %d), the restore will not work after this deletion.";
    public static final String LEVEL_WARNING = "WARNING";

    /**
     * Verify what is left after the purge of the scope.
     * ERROR: a partial backup is deleted while a later partial backup of the same sequence is kept: to restore from a partial backup,
     * Zeebe starts from the previous complete backup and applies the partial ones one by one.
     * ERROR too: a complete backup is deleted while the partial backups after it are kept (they lose their base).
     * WARNING: no complete backup is left.
     *
     * @return the message, or null when the purge is safe
     */
    public static PurgeOperation.Message checkScope(List<BackupInfo> allBackups, List<BackupInfo> scope) {
        if (scope == null || scope.isEmpty()) {
            return null;
        }
        java.util.Set<Long> purged = new java.util.HashSet<>();
        scope.forEach(b -> purged.add(b.backupId));
        List<BackupInfo> sorted = new ArrayList<>(allBackups);
        sorted.sort(java.util.Comparator.comparingLong(b -> b.backupId));

        // the sequence of partial backups: it ends at a complete backup (the list is read from the oldest to the newest)
        boolean keptPartialLater = false;
        // the partial backup kept which is the nearest after the backup read
        long nearestKeptPartial = 0;
        for (int i = sorted.size() - 1; i >= 0; i--) {
            BackupInfo backup = sorted.get(i);
            if (backup.status == BackupInfo.Status.COMPLETED) {
                if (keptPartialLater && purged.contains(backup.backupId)) {
                    // the base of the partial backups after it is deleted
                    return new PurgeOperation.Message(LEVEL_ERROR, MESSAGE_PARTIAL_SEQUENCE.formatted(nearestKeptPartial));
                }
                keptPartialLater = false;
            } else if (backup.status == BackupInfo.Status.PARTIALBACKUP) {
                if (purged.contains(backup.backupId)) {
                    if (keptPartialLater) {
                        return new PurgeOperation.Message(LEVEL_ERROR, MESSAGE_PARTIAL_SEQUENCE.formatted(backup.backupId));
                    }
                } else {
                    keptPartialLater = true;
                    nearestKeptPartial = backup.backupId;
                }
            }
        }
        boolean completeKept = sorted.stream().anyMatch(b -> b.status == BackupInfo.Status.COMPLETED && !purged.contains(b.backupId));
        if (!completeKept) {
            return new PurgeOperation.Message(LEVEL_WARNING, "You must have a complete backup to be able to restore");
        }
        return null;
    }
}
