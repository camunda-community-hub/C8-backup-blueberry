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
    void theIdAndTheDateMustBothMatch() {
        PurgeOperation operation = PurgeManager.computeScope(backups, 3L, LocalDateTime.parse("2026-12-02T10:30:00"), PurgeManager.BACKUPSCOPE.UNIQUE);
        assertEquals(0, operation.numberOfBackup);
        operation = PurgeManager.computeScope(backups, 3L, LocalDateTime.parse("2026-12-02T12:00:00"), PurgeManager.BACKUPSCOPE.BEFORE);
        assertEquals(List.of(1L, 2L, 3L), ids(operation));
    }

    @Test
    void dateAsTextIsUpToTheDateIncluded() {
        PurgeOperation operation = PurgeManager.computeScope(backups, null, null, LocalDateTime.parse("2026-12-02T11:00:00"), null);
        assertEquals(List.of(1L, 2L), ids(operation));
    }

    @Test
    void twoDatesAreAnAnd() {
        PurgeOperation operation = PurgeManager.computeScope(backups, null, LocalDateTime.parse("2026-12-02T11:00:00"), LocalDateTime.parse("2026-12-02T10:30:00"), null);
        assertEquals(List.of(1L), ids(operation));
    }

    @Test
    void idAndDatesAreAnAnd() {
        PurgeOperation operation = PurgeManager.computeScope(backups, 2L, null, LocalDateTime.parse("2026-12-02T10:30:00"), PurgeManager.BACKUPSCOPE.BEFORE);
        assertEquals(List.of(1L), ids(operation));
    }

    private static BackupInfo withStatus(long id, BackupInfo.Status status) {
        BackupInfo info = new BackupInfo();
        info.backupId = id;
        info.status = status;
        return info;
    }

    // 100, 99, 98 partial, 97 complete, 95 partial
    private final List<BackupInfo> chain = List.of(
            withStatus(100, BackupInfo.Status.PARTIALBACKUP), withStatus(99, BackupInfo.Status.PARTIALBACKUP),
            withStatus(98, BackupInfo.Status.PARTIALBACKUP), withStatus(97, BackupInfo.Status.COMPLETED),
            withStatus(95, BackupInfo.Status.PARTIALBACKUP));

    private PurgeOperation.Message check(long... purged) {
        List<BackupInfo> scope = chain.stream().filter(b -> java.util.Arrays.stream(purged).anyMatch(p -> p == b.backupId)).toList();
        return PurgeManager.checkScope(chain, scope);
    }

    @Test
    void deletingTheLastPartialsOfTheSequenceIsFine() {
        assertEquals(null, check(100));
        assertEquals(null, check(100, 99));
        assertEquals(null, check(95));
    }

    @Test
    void deletingAPartialInTheMiddleOfTheSequenceIsAnError() {
        assertEquals("ERROR", check(99).level());
        assertEquals("ERROR", check(98).level());
    }

    @Test
    void deletingACompleteBackupWithPartialsAfterItIsAnError() {
        PurgeOperation.Message message = check(97);
        assertEquals("ERROR", message.level());
        assertEquals(true, message.content().contains("(backup 98)"));
    }

    @Test
    void deletingTheLastCompleteWithoutPartialsAfterIsAWarning() {
        List<BackupInfo> list = List.of(withStatus(2, BackupInfo.Status.COMPLETED), withStatus(1, BackupInfo.Status.PARTIALBACKUP));
        assertEquals("WARNING", PurgeManager.checkScope(list, List.of(list.get(0))).level());
    }

    @Test
    void keepPartialConsistentAddsThePartialsAfter() {
        // 97 complete selected: 98, 99, 100 are partial and follow it
        PurgeOperation operation = PurgeManager.computeScope(chain, 97L, null, null, PurgeManager.BACKUPSCOPE.UNIQUE, true);
        assertEquals(List.of(97L, 98L, 99L, 100L), operation.backups.stream().map(b -> b.backupId).sorted().toList());
        // 95 is partial, and 97 (complete) follows: nothing is added
        operation = PurgeManager.computeScope(chain, 95L, null, null, PurgeManager.BACKUPSCOPE.UNIQUE, true);
        assertEquals(List.of(95L), ids(operation));
        operation = PurgeManager.computeScope(chain, 98L, null, null, PurgeManager.BACKUPSCOPE.UNIQUE, true);
        assertEquals(List.of(98L, 99L, 100L), operation.backups.stream().map(b -> b.backupId).sorted().toList());
        assertEquals(null, operation.message);
    }

    @Test
    void withoutKeepPartialConsistentNothingIsAdded() {
        PurgeOperation operation = PurgeManager.computeScope(chain, 98L, null, null, PurgeManager.BACKUPSCOPE.UNIQUE, false);
        assertEquals(List.of(98L), ids(operation));
        assertEquals("ERROR", operation.message.level());
    }

    @Test
    void noMessageWhenNothingIsSelected() {
        assertEquals(null, check());
    }

    @Test
    void nothingSelectedNothingInTheScope() {
        PurgeOperation operation = PurgeManager.computeScope(backups, null, null, null);
        assertEquals(0, operation.numberOfBackup);
    }
}
