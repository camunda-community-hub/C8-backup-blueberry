package io.camunda.blueberry.operation.backup;

import io.camunda.blueberry.connect.BackupConnectInt;
import io.camunda.blueberry.connect.BackupInfo;
import io.camunda.blueberry.exception.BackupException;
import io.camunda.blueberry.exception.OperationException;
import io.camunda.blueberry.operation.OperationLog;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class BackupManagerPartialTest {

    @Test
    void completeWhenAllRequiredComponentsPresent() {
        BackupInfo info = new BackupInfo();
        info.backupId = 10;
        info.status = BackupInfo.Status.COMPLETED;
        info.components = new HashSet<>(Set.of(
                BackupConnectInt.COMPONENT.SECONDARYSTORAGE,
                BackupConnectInt.COMPONENT.OPTIMIZE,
                BackupConnectInt.COMPONENT.ZEEBE));

        Set<BackupConnectInt.COMPONENT> required = EnumSet.of(
                BackupConnectInt.COMPONENT.SECONDARYSTORAGE,
                BackupConnectInt.COMPONENT.OPTIMIZE,
                BackupConnectInt.COMPONENT.ZEEBE);

        BackupCompleteness.Detail detail = BackupCompleteness.fromBackup(info, required);

        assertTrue(detail.complete());
        assertTrue(detail.missingComponents().isEmpty());
        assertEquals(3, detail.presentComponents().size());
    }

    @Test
    void incompleteWhenComponentMissing() {
        BackupInfo info = new BackupInfo();
        info.backupId = 11;
        info.status = BackupInfo.Status.COMPLETED;
        info.components = new HashSet<>(Set.of(BackupConnectInt.COMPONENT.SECONDARYSTORAGE));

        Set<BackupConnectInt.COMPONENT> required = EnumSet.of(
                BackupConnectInt.COMPONENT.SECONDARYSTORAGE,
                BackupConnectInt.COMPONENT.ZEEBE);

        BackupCompleteness.Detail detail = BackupCompleteness.fromBackup(info, required);

        assertFalse(detail.complete());
        assertEquals(1, detail.presentComponents().size());
        assertTrue(detail.missingComponents().contains("ZEEBE"));
    }

    @Test
    void partialBackupStatusAlignsWithMissingComponents() {
        BackupInfo info = new BackupInfo();
        info.backupId = 12;
        info.status = BackupInfo.Status.PARTIALBACKUP;
        info.components = new HashSet<>(Set.of(
                BackupConnectInt.COMPONENT.SECONDARYSTORAGE,
                BackupConnectInt.COMPONENT.OPTIMIZE));

        Set<BackupConnectInt.COMPONENT> required = EnumSet.of(
                BackupConnectInt.COMPONENT.SECONDARYSTORAGE,
                BackupConnectInt.COMPONENT.OPTIMIZE,
                BackupConnectInt.COMPONENT.ZEEBE);

        BackupCompleteness.Detail detail = BackupCompleteness.fromBackup(info, required);

        assertFalse(detail.complete());
        assertTrue(detail.missingComponents().contains("ZEEBE"));
    }

    @Test
    void requiredSetOmitsInactiveOptimize() {
        List<BackupConnectInt> components = List.of(
                stub(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, true),
                stub(BackupConnectInt.COMPONENT.OPTIMIZE, false),
                stub(BackupConnectInt.COMPONENT.ZEEBE, true));

        Set<BackupConnectInt.COMPONENT> required = BackupCompleteness.requiredActiveComponents(components);

        assertFalse(required.contains(BackupConnectInt.COMPONENT.OPTIMIZE));
        assertEquals(EnumSet.of(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, BackupConnectInt.COMPONENT.ZEEBE),
                required);
    }

    @Test
    void activeOptimizeRequiresTheZeebeRecordToo() {
        List<BackupConnectInt> components = List.of(
                stub(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, true),
                stub(BackupConnectInt.COMPONENT.OPTIMIZE, true),
                stub(BackupConnectInt.COMPONENT.ZEEBE, true));

        Set<BackupConnectInt.COMPONENT> required = BackupCompleteness.requiredActiveComponents(components);

        assertEquals(EnumSet.of(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, BackupConnectInt.COMPONENT.OPTIMIZE,
                BackupConnectInt.COMPONENT.ZEEBE, BackupConnectInt.COMPONENT.ZEEBERECORD), required);
    }

    private static BackupConnectInt stub(BackupConnectInt.COMPONENT component, boolean active) {
        return new BackupConnectInt() {
            @Override
            public boolean isActive() {
                return active;
            }

            @Override
            public BackupConnectInt.COMPONENT getComponent() {
                return component;
            }

            @Override
            public BackupOperation backup(Long backupId, OperationLog operationLog) throws BackupException {
                return null;
            }

            @Override
            public BackupOperation waitBackup(Long backupId, OperationLog operationLog) throws BackupException {
                return null;
            }

            @Override
            public List<BackupInfo> getListBackups() throws OperationException {
                return List.of();
            }

            @Override
            public String getUrlListBackup() {
                return "";
            }
        };
    }
}


