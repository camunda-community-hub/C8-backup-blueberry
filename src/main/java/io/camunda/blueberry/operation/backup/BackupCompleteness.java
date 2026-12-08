package io.camunda.blueberry.operation.backup;

import io.camunda.blueberry.connect.BackupConnectInt;
import io.camunda.blueberry.connect.BackupInfo;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Derives complete / partial backup status from merged {@link BackupInfo} and active components.
 */
public final class BackupCompleteness {

    private BackupCompleteness() {
    }

    public static Set<BackupConnectInt.COMPONENT> requiredActiveComponents(
            List<BackupConnectInt> components) {
        Set<BackupConnectInt.COMPONENT> required = components.stream()
                .filter(BackupConnectInt::isActive)
                .map(BackupConnectInt::getComponent)
                .collect(Collectors.toCollection(java.util.HashSet::new));
        // Optimize reads the Zeebe records: their snapshot is part of the backup
        if (required.contains(BackupConnectInt.COMPONENT.OPTIMIZE)) {
            required.add(BackupConnectInt.COMPONENT.ZEEBERECORD);
        }
        return required;
    }

    public static Detail fromBackup(BackupInfo backupInfo, Set<BackupConnectInt.COMPONENT> required) {
        List<String> present = backupInfo.components.stream()
                .sorted(Comparator.comparing(Enum::name))
                .map(Enum::name)
                .collect(Collectors.toCollection(ArrayList::new));

        List<String> missing = required.stream()
                .filter(c -> !backupInfo.components.contains(c))
                .sorted(Comparator.comparing(Enum::name))
                .map(Enum::name)
                .collect(Collectors.toCollection(ArrayList::new));

        String status = backupInfo.status == null ? "" : backupInfo.status.name();
        boolean complete = backupInfo.status == BackupInfo.Status.COMPLETED && missing.isEmpty();

        return new Detail(backupInfo.backupId, complete, present, missing, status);
    }

    public static List<Detail> fromList(List<BackupInfo> backups, Set<BackupConnectInt.COMPONENT> required) {
        return backups.stream()
                .map(b -> fromBackup(b, required))
                .toList();
    }

    public record Detail(
            long backupId,
            boolean complete,
            List<String> presentComponents,
            List<String> missingComponents,
            String backupStatus
    ) {
    }
}


