package io.camunda.blueberry.operation.purge;


import io.camunda.blueberry.connect.BackupInfo;
import io.camunda.blueberry.exception.OperationException;
import io.camunda.blueberry.operation.backup.BackupManager;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Component
public class PurgeManager {

    /**
     * How the backupId is used
     */
    public enum BACKUPSCOPE {UNIQUE, BEFORE}

    private final BackupManager backupManager;

    public PurgeManager(BackupManager backupManager) {
        this.backupManager = backupManager;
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
