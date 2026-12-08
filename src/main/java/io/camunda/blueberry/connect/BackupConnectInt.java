package io.camunda.blueberry.connect;

import io.camunda.blueberry.exception.BackupException;
import io.camunda.blueberry.exception.OperationException;
import io.camunda.blueberry.operation.OperationLog;

import java.util.ArrayList;
import java.util.List;

public interface BackupConnectInt {

    /**
     * True is the component is active in the cluster
     *
     * @return
     */
    boolean isActive();

    COMPONENT getComponent();

    BackupOperation backup(Long backupId, OperationLog operationLog) throws BackupException;

    BackupOperation waitBackup(Long backupId, OperationLog operationLog) throws BackupException;

    List<BackupInfo> getListBackups() throws OperationException;

    String getUrlListBackup();

    /**
     * Delete the backup of this component. DESTRUCTIVE. A component which does not have the backup is not in error: there is nothing to delete.
     * By default a component has nothing to delete.
     *
     * @throws OperationException the backup exists, and can't be deleted
     */
    default void deleteBackup(long backupId, OperationLog operationLog) throws OperationException {
    }

    /**
     * Difference between CONNECT and COMPONENT
     * A CONNECT is a class to connect a tool to save. For example, ElasticSearch, Postgres, SqlServer, Zeebe are CONNECT
     * a COMPONENT is a artefact to backup. For example, when Optmize is ONE, we have SecondaryStorage, Zeebe, Optimize, ZeebeRecord.
     * And a CONNECT can serve 2 component: ElasticSearch server SECONDARYTORAGE and ZEEBERECORD
     *
     *
     * The components Blueberry backs up and restores. SECONDARYSTORAGE is the secondary storage of the cluster (Elasticsearch, OpenSearch,
     * a database): its implementation is given by the SecondaryStorageFactory. Operate and Tasklist are no longer separate
     * applications since 8.10: their data is in the secondary storage, backed up with Zeebe.
     */
    /**
     * ZEEBERECORD: the snapshot of the Zeebe records in Elasticsearch, read by Optimize. It exists only when Optimize is active
     */
    enum COMPONENT {OPTIMIZE, ZEEBE, SECONDARYSTORAGE, ZEEBERECORD}

    class BackupOperation {
        public List<String> listSnapshots = new ArrayList<>();
        public int status;
        public String title;
        public String message;
        /**
         * the id chosen by the component, when the component chooses it (Zeebe in continuous backup)
         */
        public Long backupId;

        public boolean isOk() {
            return status == 200 || status == 202; // Accept both 200 (Operate, Tasklist) and 202 (Optimize)
        }
    }

}
