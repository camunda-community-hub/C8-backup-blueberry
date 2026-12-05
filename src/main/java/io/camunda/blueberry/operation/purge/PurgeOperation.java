package io.camunda.blueberry.operation.purge;

import io.camunda.blueberry.connect.BackupInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * The result of the calculation of a purge: which backups would be purged
 */
public class PurgeOperation {

    /**
     * Number of backups in the scope
     */
    public int numberOfBackup;

    /**
     * The backups in the scope
     */
    public List<BackupInfo> backups = new ArrayList<>();

    /**
     * A problem the purge of this scope would create. Null when none
     *
     * @param level   ERROR or WARNING
     * @param content the explanation
     */
    public record Message(String level, String content) {
    }

    public Message message;
}
