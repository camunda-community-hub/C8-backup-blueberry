package io.camunda.blueberry.operation.purge;

import io.camunda.blueberry.connect.BackupInfo;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PurgeManagerTest {

    private static BackupInfo backup(long id, String time) {
        BackupInfo info = new BackupInfo();
        info.backupId = id;
        info.backupTime = LocalDateTime.parse(time);
        return info;
    }

    private final List<BackupInfo> backups = List.of(
            backup(1, "2026-12-02T10:00:00"),
            backup(2, "2026-12-02T11:00:00"),
            backup(3, "2026-12-02T12:00:00"));

    private static List<Long> ids(PurgeOperation operation) {
        return operation.backups.stream().map(b -> b.backupId).toList();
    }

    @Test
    void uniqueNumber() {
        PurgeOperation operation = PurgeManager.computeScope(backups, 2L, null, PurgeManager.BACKUPSCOPE.UNIQUE);
        assertEquals(List.of(2L), ids(operation));
        assertEquals(1, operation.numberOfBackup);
    }

    @Test
    void allBeforeTheNumberIncluded() {
        PurgeOperation operation = PurgeManager.computeScope(backups, 2L, null, PurgeManager.BACKUPSCOPE.BEFORE);
        assertEquals(List.of(1L, 2L), ids(operation));
        assertEquals(2, operation.numberOfBackup);
    }

    @Test
    void upToTheDateIncluded() {
        PurgeOperation operation = PurgeManager.computeScope(backups, null, LocalDateTime.parse("2026-12-02T11:00:00"), null);
        assertEquals(List.of(1L, 2L), ids(operation));
    }

    @Test
    void theIdAndTheDateAreAdded() {
        PurgeOperation operation = PurgeManager.computeScope(backups, 3L, LocalDateTime.parse("2026-12-02T10:30:00"), PurgeManager.BACKUPSCOPE.UNIQUE);
        assertEquals(List.of(1L, 3L), ids(operation));
    }

    @Test
    void nothingSelectedNothingInTheScope() {
        PurgeOperation operation = PurgeManager.computeScope(backups, null, null, null);
        assertEquals(0, operation.numberOfBackup);
    }
}
