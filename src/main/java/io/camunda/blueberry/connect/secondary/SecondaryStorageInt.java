package io.camunda.blueberry.connect.secondary;

import io.camunda.blueberry.connect.BackupConnectInt;
import io.camunda.blueberry.exception.OperationException;
import io.camunda.blueberry.operation.OperationLog;

import java.util.List;

/**
 * A secondary storage of the cluster (Elasticsearch, OpenSearch, a database). It is backed up like the other components.
 */
public interface SecondaryStorageInt extends BackupConnectInt {

    /**
     * The folder of the container where this storage keeps the files of its backups (the dump of a database). Null: the storage keeps
     * nothing in the container (Elasticsearch writes its snapshots itself).
     */
    /**
     * @return true (the default) if the backup files are copied into the container of the backups, false if they stay where the tool wrote them
     * (secondarystorage.<storage>.moveInContainer)
     */
    /**
     * @return the value of secondarystorage.<storage>.moveInContainer as it is set, null if the storage has no such parameter
     */
    default Boolean getMoveInContainerSetting() {
        return null;
    }

    default boolean isMoveInContainer() {
        return true;
    }

    default String getStorageDirectory() {
        return null;
    }

    /**
     * Check that Blueberry can run the tools it needs to back up and restore this storage. One result per tool. Nothing is changed.
     * Elasticsearch needs none.
     */
    default List<Check> checkTools() {
        return List.of();
    }

    /**
     * Check that Blueberry knows how to reach the database: host, port, database, user, password. The cluster says it (the actuator),
     * else the configuration of Blueberry. One result per piece of information. Elasticsearch has none (its address is blueberry.elasticsearchUrl).
     */
    default List<Check> checkEnvironment() {
        return List.of();
    }

    /**
     * @return the version of the database server (asked to the database), empty if it is not a database or if it does not answer
     */
    default String getDatabaseVersion() {
        return "";
    }

    /**
     * Check that the storage answers. Does not change anything.
     *
     * @return CONNECTED, NOT_CONNECTED, or NO_IMPLEMENTATION when the storage can't be checked
     */
    default PingStatus ping() {
        return PingStatus.NO_IMPLEMENTATION;
    }

    /**
     * Name of the storage, used by the configuration (blueberry.secondaryStorage) and by the factory
     */
    String getName();

    /**
     * Other names of the storage: "postgresql" for "Postgres". The case and the separators are ignored.
     */
    default List<String> getAliases() {
        return List.of();
    }

    /**
     * @return true for a database (PostgreSQL, SQL Server): its restore must be done BEFORE the restore of Zeebe, which reads the
     * exporter position in it. An Elasticsearch restore is validated by a dry run of the restore of Zeebe before it starts.
     */
    default boolean isDatabase() {
        return false;
    }

    /**
     * @return true if Blueberry restores this storage (see {@link #restore(long, OperationLog)})
     */
    default boolean supportsRestore() {
        return false;
    }

    /**
     * Check, without changing anything, that the backup can be restored: the backup exists, is complete.
     *
     * @throws OperationException the backup can't be restored. The message says why.
     */
    default void checkRestorable(long backupId, OperationLog operationLog) throws OperationException {
    }

    /**
     * Check the index templates (Elasticsearch, OpenSearch): the restore of the snapshots does not recreate them. Nothing to do for a database.
     *
     * @throws OperationException the templates are missing
     */
    default void checkTemplates(OperationLog operationLog) throws OperationException {
    }

    /**
     * Restore the storage from the backup. DESTRUCTIVE: the current content is replaced. It is called by the restore
     * of the cluster, when the cluster is in recovery mode.
     *
     * @throws OperationException the restore failed
     */
    default void restore(long backupId, OperationLog operationLog) throws OperationException {
        throw new OperationException(OperationException.BLUEBERRYERRORCODE.CHECK, 400, "Restore not available",
                "Blueberry can't restore the secondary storage [" + getName() + "]");
    }

    /**
     * Result of {@link #ping()}
     */
    enum PingStatus {
        CONNECTED, NOT_CONNECTED, NO_IMPLEMENTATION
    }

    /**
     * The result of one verification of the storage: a tool it needs (pg_dump...), or a piece of information to reach it (database, user...)
     *
     * @param success true if the verification is correct
     * @param action  what is checked, with the value or the version found when it works
     * @param command the command run, or where the information comes from
     * @param detail  why it fails, empty when it works
     */
    record Check(boolean success, String action, String command, String detail) {
    }
}
