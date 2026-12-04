package io.camunda.blueberry.operation.backup;


import io.camunda.blueberry.config.BlueberryConfig;
import io.camunda.blueberry.connect.BackupConnectInt;
import io.camunda.blueberry.connect.BackupInfo;
import io.camunda.blueberry.connect.OptimizeConnect;
import io.camunda.blueberry.connect.ZeebeConnect;
import io.camunda.blueberry.connect.secondary.ElasticSearchConnect;
import io.camunda.blueberry.connect.secondary.SecondaryStorageFactory;
import io.camunda.blueberry.exception.BackupException;
import io.camunda.blueberry.exception.OperationException;
import io.camunda.blueberry.operation.OperationLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * This class is in charge to start a backup,
 */
@Component
public class BackupManager {
    final OptimizeConnect optimizeConnect;
    final ZeebeConnect zeebeConnect;
    final ElasticSearchConnect elasticSearchConnect;
    final BlueberryConfig blueberryConfig;
    private final SecondaryStorageFactory secondaryStorageFactory;
    Logger logger = LoggerFactory.getLogger(BackupManager.class);
    List<BackupConnectInt> listBackupComponents;
    private BackupJob backupJob;
    // Not in the constructor: the tag is optional
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private io.camunda.blueberry.backupname.BackupTagFactory backupTagFactory;

    public BackupManager(OptimizeConnect optimizeConnect,
                         ZeebeConnect zeebeConnect,
                         SecondaryStorageFactory secondaryStorageFactory,
                         ElasticSearchConnect elasticSearchConnect,
                         BlueberryConfig blueberryConfig,
                         List<BackupConnectInt> listBackupComponents) {
        this.optimizeConnect = optimizeConnect;
        this.elasticSearchConnect = elasticSearchConnect;
        this.zeebeConnect = zeebeConnect;
        this.secondaryStorageFactory = secondaryStorageFactory;
        this.blueberryConfig = blueberryConfig;
        this.listBackupComponents = listBackupComponents;
    }

    public synchronized void startBackup(BackupParameter backupParameter) throws OperationException {
        // Verify first is there is not already a backup in progress
        if (backupJob != null && backupJob.getJobStatus() == BackupJob.JOBSTATUS.INPROGRESS)
            throw new BackupException(null, 400, "Job Already in progress", "In Progress[" + backupJob.getBackupId() + "]", backupJob.getBackupId());
        // start a backup, asynchronously
        backupJob = new BackupJob(optimizeConnect, zeebeConnect, secondaryStorageFactory, elasticSearchConnect, blueberryConfig,  new OperationLog());
        Long backupId = null;
        BACKUPIDPOLICY backupPolicy = backupParameter.getBackupPolicy();
        switch (backupPolicy) {
            case BACKUPIDPOLICY.NEXTID:
                logger.info("No backup is provided, calculate the new Id");
                // calculate a new backup ID
                long maxId = 0;
                try {
                    ListBackupResult listBackup = getListBackups();
                    for (BackupInfo info : listBackup.listBackups) {
                        if (info.backupId > maxId)
                            maxId = info.backupId;
                    }

                } catch (OperationException e) {
                    logger.error("Error when accessing the list of Backup: {}", e);
                    throw new BackupException(null, e.getStatus(), e.getError(), e.getMessage(), backupId);
                }
                backupId = maxId + 1;
                logger.info("NEXTID policy: calculate from the list +1 : {}", backupId);
                break;

            case BACKUPIDPOLICY.TIMEBACKUP:
                DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyyMMddHHmm");
                String backupIdSt = ZonedDateTime.now(ZoneId.of(ZoneOffset.UTC.getId())).format(formatter);
                backupId = Long.parseLong(backupIdSt);
                logger.info("TIMEBACKUP policy: calculate from the list +1 : {}", backupId);
                break;

            case BACKUPIDPOLICY.EXPLICIT:
                backupId = backupParameter.backupId;
                if (backupId == null)
                    throw OperationException.getInstanceFromCode(OperationException.BLUEBERRYERRORCODE.NO_BACKUPID, "No backupId is given with an explicit policy", "Provide a backupId");
                logger.info("TIMEBACKUP policy: calculate from the list +1 : {}", backupId);
        }
        // The job saves the tag, once the backup id is known
        backupJob.setTag(backupParameter.tag);
        backupJob.setBackupTagFactory(backupTagFactory);
        // Start in a new thread
        startBackupAsynchronously(backupId);

    }

    private void startBackupAsynchronously(final long backupId) throws BackupException {
        new Thread(() -> {
            try {
                backupJob.backup(backupId);
            } catch (BackupException e) {
                logger.error("BackupId[" + backupId + "] failed", e);
            }
        }).start();
    }


    /**
     * If a job is started, then a backupJob exist.
     * If the backup is terminated, then the backupJob is still available, with a status "TERMINATED"
     *
     * @return the backup job
     */
    public BackupJob getBackupJob() {
        return backupJob;
    }

    /**
     * Return the list of backup
     * All components are asking its backup, to establish a complete list
     *
     * @return
     */
    public ListBackupResult getListBackups() throws OperationException {
        ListBackupResult listBackupResult = new ListBackupResult();
        for (BackupConnectInt backupComponent : listBackupComponents) {
            // Only the components of the cluster are explored: Optimize is optional, the secondary storage is the one of the cluster
            if (!backupComponent.isActive()) {
                continue;
            }
            try {
                mergeListBackups(listBackupResult.listBackups, backupComponent.getListBackups());
                listBackupResult.listUrls.put(backupComponent.getComponent().name(), backupComponent.getUrlListBackup());
            } catch (OperationException e) {
                logger.error("Zeebe Error when accessing the list of Backups: {}", e);
                listBackupResult.listErrors.add(e);
            }
        }
        // Update the status on each backup according the list of components
        // Several beans can be the same component (the Elasticsearch of the Zeebe records and the secondary storage): compare the components, not the beans
        Set<BackupConnectInt.COMPONENT> required = BackupCompleteness.requiredActiveComponents(listBackupComponents);
        for (BackupInfo backupInfo : listBackupResult.listBackups) {
            if (backupInfo.status.equals(BackupInfo.Status.COMPLETED) && !backupInfo.components.containsAll(required)) {
                backupInfo.status = BackupInfo.Status.PARTIALBACKUP;
            }
        }

        listBackupResult.listBackups = listBackupResult.listBackups.stream()
                .sorted(Comparator.comparingLong(BackupInfo::getBackupId))
                .toList();
        return listBackupResult;
    }

    /**
     * For each backup, which components have it, and does it have all the active components (Zeebe, the secondary
     * storage, Optimize): used by the dashboard, the backup list and the preflight of the restore
     */
    public List<BackupCompleteness.Detail> getBackupCompletenessDetails() throws OperationException {
        ListBackupResult listBackupResult = getListBackups();
        var required = BackupCompleteness.requiredActiveComponents(listBackupComponents);
        return BackupCompleteness.fromList(listBackupResult.listBackups, required);
    }

    /**
     * Merge the two list
     *
     * @param referenceList reference list
     * @param newList       new list to merge
     * @return the reference list
     */
    private List<BackupInfo> mergeListBackups(List<BackupInfo> referenceList, List<BackupInfo> newList) {
        for (BackupInfo backupInfo : newList) {
            Optional<BackupInfo> result = referenceList.stream()
                    .filter(b -> b.backupId == backupInfo.backupId)
                    .findFirst();
            if (result.isPresent())
                result.get().components.addAll(backupInfo.components);
            else
                referenceList.add(backupInfo);
        }
        return referenceList;


    }

    public enum BACKUPIDPOLICY {EXPLICIT, NEXTID, TIMEBACKUP}

    public static class BackupParameter {

        /**
         * the nextId is keep for ascendant
         */
        public Boolean nextId;
        public BACKUPIDPOLICY backupPolicy;
        public Long backupId;
        /**
         * A tag to find the backup in the list (optional)
         */
        public String tag;

        public BACKUPIDPOLICY getBackupPolicy() {
            if (backupPolicy == null && nextId != null)
                return BACKUPIDPOLICY.NEXTID;
            if (backupPolicy == null)
                return BACKUPIDPOLICY.TIMEBACKUP;
            return backupPolicy;

        }
    }

    public class ListBackupResult {
        public List<BackupInfo> listBackups = new ArrayList<>();
        public List<OperationException> listErrors = new ArrayList<>();
        public Map<String, String> listUrls = new HashMap<>();
    }
}
