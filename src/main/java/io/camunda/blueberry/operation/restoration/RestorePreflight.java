package io.camunda.blueberry.operation.restoration;

import io.camunda.blueberry.connect.BackupInfo;
import io.camunda.blueberry.operation.backup.BackupCompleteness;

import java.util.List;
import java.util.Optional;

public final class RestorePreflight {

    private RestorePreflight() {
    }

    public static Result evaluate(
            long backupId,
            List<BackupCompleteness.Detail> allBackups) {
        return evaluate(backupId, allBackups, false);
    }

    /**
     * @param continuous the cluster takes continuous backups (scheduler): its backups hold the Zeebe backup only, the secondary storage is kept
     *                   in sync by the cluster. A completed Zeebe backup is then enough to plan a restore.
     */
    public static Result evaluate(
            long backupId,
            List<BackupCompleteness.Detail> allBackups, boolean continuous) {
        Optional<BackupCompleteness.Detail> match = allBackups.stream()
                .filter(d -> d.backupId() == backupId)
                .findFirst();
        String doc = RestoreJob.RESTORE_DOC;

        if (match.isEmpty()) {
            return new Result(false, backupId, false, List.of(), List.of(), "",
                    "No backup found for ID " + backupId + ".", doc);
        }

        BackupCompleteness.Detail detail = match.get();
        if (BackupInfo.Status.IN_PROGRESS.name().equals(detail.backupStatus())) {
            return new Result(false, backupId, false, detail.presentComponents(), detail.missingComponents(),
                    detail.backupStatus(),
                    "Backup is still in progress.", doc);
        }
        if (continuous && detail.presentComponents().contains("ZEEBE")
                && !BackupInfo.Status.FAILED.name().equals(detail.backupStatus())) {
            return new Result(true, backupId, detail.complete(), detail.presentComponents(), detail.missingComponents(),
                    detail.backupStatus(),
                    "Continuous backup: the Zeebe backup is enough to plan a restore.", doc);
        }
        if (!detail.complete()) {
            return new Result(false, backupId, false, detail.presentComponents(), detail.missingComponents(),
                    detail.backupStatus(),
                    "Backup is incomplete. Missing components: " + String.join(", ", detail.missingComponents()), doc);
        }

        return new Result(true, backupId, true, detail.presentComponents(), detail.missingComponents(),
                detail.backupStatus(),
                "Backup is complete and eligible for restore planning.", doc);
    }

    public record Result(
            boolean allowed,
            long backupId,
            boolean complete,
            List<String> presentComponents,
            List<String> missingComponents,
            String backupStatus,
            String message,
            String docsRestoreUrl
    ) {
    }
}
