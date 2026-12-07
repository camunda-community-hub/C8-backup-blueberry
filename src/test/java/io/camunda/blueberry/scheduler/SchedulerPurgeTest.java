package io.camunda.blueberry.scheduler;

import io.camunda.blueberry.connect.BackupInfo;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SchedulerPurgeTest {

    private static BackupInfo backup(long id, BackupInfo.Status status, String time) {
        BackupInfo info = new BackupInfo();
        info.backupId = id;
        info.status = status;
        info.backupTime = LocalDateTime.parse(time);
        return info;
    }

    private static final BackupInfo.Status C = BackupInfo.Status.COMPLETED;
    private static final BackupInfo.Status P = BackupInfo.Status.PARTIALBACKUP;

    @Test
    void oldBackupsAreDeleted() {
        List<BackupInfo> list = List.of(backup(1, C, "2026-12-01T00:00:00"), backup(2, C, "2026-12-02T00:00:00"), backup(3, C, "2026-12-03T00:00:00"));
        assertEquals(List.of(1L, 2L), SchedulerPurge.computeBackupsToDelete(list, LocalDateTime.parse("2026-12-02T12:00:00"), true));
    }

    @Test
    void partialKeptKeepsItsCompleteBackup() {
        // 1 C, 2 C, 3 P (kept): the scope 1..2 would orphan 3: 2 is kept
        List<BackupInfo> list = List.of(backup(1, C, "2026-12-01T00:00:00"), backup(2, C, "2026-12-02T00:00:00"), backup(3, P, "2026-12-03T00:00:00"));
        assertEquals(List.of(1L), SchedulerPurge.computeBackupsToDelete(list, LocalDateTime.parse("2026-12-02T12:00:00"), true));
        assertEquals(List.of(1L, 2L), SchedulerPurge.computeBackupsToDelete(list, LocalDateTime.parse("2026-12-02T12:00:00"), false));
    }

    @Test
    void explainsWhyACandidateIsKept() {
        // 1 C, 2 P (candidates), 3 P (kept): the series from the complete backup 1 is kept
        List<BackupInfo> list = List.of(backup(1, C, "2026-12-01T00:00:00"), backup(2, P, "2026-12-02T00:00:00"), backup(3, P, "2026-12-03T00:00:00"));
        SchedulerPurge.PurgePlan plan = SchedulerPurge.computePurgePlan(list, LocalDateTime.parse("2026-12-02T12:00:00"), true);
        assertEquals(List.of(), plan.toDelete());
        org.junit.jupiter.api.Assertions.assertTrue(plan.message().contains("[1, 2]"), plan.message());
        org.junit.jupiter.api.Assertions.assertTrue(plan.message().contains("backup 3 is not a candidate and is PARTIAL"), plan.message());
        org.junit.jupiter.api.Assertions.assertTrue(plan.message().contains("complete backup 1"), plan.message());
    }

    @Test
    void theLastCompleteBackupAndItsPartialsAreKept() {
        // the newest complete backup 2 and the partial 3 after it are all older than the limit: they are kept, the old backup 1 goes
        List<BackupInfo> list = List.of(backup(1, C, "2026-12-01T00:00:00"), backup(2, C, "2026-12-02T00:00:00"), backup(3, P, "2026-12-03T00:00:00"));
        SchedulerPurge.PurgePlan plan = SchedulerPurge.computePurgePlan(list, LocalDateTime.parse("2026-12-10T00:00:00"), true);
        assertEquals(List.of(1L), plan.toDelete());
        org.junit.jupiter.api.Assertions.assertTrue(plan.message().contains("[2, 3]"), plan.message());
        org.junit.jupiter.api.Assertions.assertTrue(plan.message().contains("last complete backup 2"), plan.message());
    }

    @Test
    void partialsBetweenAreKeptToo() {
        // 1 C, 2 P, 3 P (kept)
        List<BackupInfo> list = List.of(backup(1, C, "2026-12-01T00:00:00"), backup(2, P, "2026-12-02T00:00:00"), backup(3, P, "2026-12-03T00:00:00"));
        assertEquals(List.of(), SchedulerPurge.computeBackupsToDelete(list, LocalDateTime.parse("2026-12-02T12:00:00"), true));
    }

    @Test
    void oneCompleteBackupIsAlwaysKept() {
        List<BackupInfo> list = List.of(backup(1, C, "2026-12-01T00:00:00"), backup(2, C, "2026-12-02T00:00:00"), backup(3, P, "2026-12-03T00:00:00"));
        // all the backups are old: the newest complete one stays, with the partial after it
        assertEquals(List.of(1L), SchedulerPurge.computeBackupsToDelete(list, LocalDateTime.parse("2026-12-10T00:00:00"), true));
    }
}
