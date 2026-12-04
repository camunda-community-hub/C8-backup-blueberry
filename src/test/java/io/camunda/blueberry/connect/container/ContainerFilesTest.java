package io.camunda.blueberry.connect.container;

import io.camunda.blueberry.platform.componentconfig.OrchestrationParameter;
import io.camunda.blueberry.platform.componentconfig.TestOrchestration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The files of the backups of a database in a container (the filesystem one: the cloud ones need an account)
 */
class ContainerFilesTest {

    private static ContainerFilesystem container(Path root) {
        OrchestrationParameter parameters = TestOrchestration.build(Map.of("container.filesystem.path", root.toString()), null);
        return new ContainerFilesystem(parameters);
    }

    @Test
    void aFileIsCopiedListedCopiedBackAndDeleted(@TempDir Path root, @TempDir Path work) throws IOException {
        ContainerFilesystem container = container(root);
        Path source = work.resolve("source.dump");
        Files.writeString(source, "data");

        assertFalse(container.folderExists("postgres"));
        assertTrue(container.getListBackup("postgres").isEmpty());

        container.copyTo(source.toFile(), "postgres", "camunda_1.dump");
        // the container does not delete the source: the caller does it when the copy is done
        assertTrue(Files.exists(source));
        assertTrue(container.folderExists("postgres"));
        List<ContainerFile> list = container.getListBackup("postgres");
        assertEquals(1, list.size());
        assertEquals("camunda_1.dump", list.get(0).name());
        assertEquals(4, list.get(0).size());

        File back = work.resolve("back.dump").toFile();
        container.copyFrom("postgres", "camunda_1.dump", back);
        assertEquals("data", Files.readString(back.toPath()));

        assertTrue(container.delete("postgres", "camunda_1.dump"));
        assertFalse(container.delete("postgres", "camunda_1.dump"));
        assertTrue(container.getListBackup("postgres").isEmpty());
    }

    @Test
    void theFolderIsCreatedAndCanBeWritten(@TempDir Path root) throws IOException {
        ContainerFilesystem container = container(root);
        container.createFolder("postgres");
        assertTrue(Files.isDirectory(root.resolve("postgres")));

        container.checkWrite("postgres");
        // the check file is deleted
        assertFalse(Files.exists(root.resolve("postgres").resolve(Container.CHECK_WRITE_FILE)));
    }

    @Test
    void aFileWhichIsNotInTheContainerCannotBeCopied(@TempDir Path root, @TempDir Path work) {
        ContainerFilesystem container = container(root);
        assertThrows(IOException.class, () -> container.copyFrom("postgres", "nothing.dump", work.resolve("x").toFile()));
    }

    @Test
    void aFolderCannotEscapeTheContainer(@TempDir Path root) {
        ContainerFilesystem container = container(root);
        assertThrows(IllegalArgumentException.class, () -> container.createFolder("../outside"));
        assertThrows(IllegalArgumentException.class, () -> container.delete("postgres", "../x"));
    }
}
