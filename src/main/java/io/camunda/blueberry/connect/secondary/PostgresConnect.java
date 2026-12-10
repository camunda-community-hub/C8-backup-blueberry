package io.camunda.blueberry.connect.secondary;

import io.camunda.blueberry.connect.BackupConnectInt;
import io.camunda.blueberry.connect.BackupInfo;
import io.camunda.blueberry.connect.container.Container;
import io.camunda.blueberry.connect.container.ContainerFile;
import io.camunda.blueberry.exception.BackupException;
import io.camunda.blueberry.exception.OperationException;
import io.camunda.blueberry.operation.OperationLog;
import io.camunda.blueberry.platform.componentconfig.OrchestrationParameter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Secondary storage: PostgreSQL (Camunda RDBMS secondary storage).
 * <p>
 * Camunda gives no API for the backup of the database: "You are responsible for backing up the RDBMS using your database
 * vendor's native tools". PostgreSQL has no SQL command to take a backup, to list the backups or to restore one: the
 * native tools are programs. Blueberry runs them:
 * <ul>
 *   <li>backup: pg_dump, custom format, in the file {localDirectory}/camunda_{backupId}.dump, then moved into the folder storageDirectoryInContainer of the container</li>
 *   <li>list: the files camunda_{backupId}.dump of the directory (the file is complete: it is written under another
 *   name, then renamed)</li>
 *   <li>restore: pg_restore --clean --if-exists --single-transaction</li>
 * </ul>
 * So pg_dump and pg_restore must be installed where Blueberry runs (package postgresql-client, or the Docker image of
 * Blueberry), with a version equal or newer to the server. The backup directory must be a directory of the machine where
 * Blueberry runs (a volume, a mounted share).
 * <p>
 * Configuration:
 * <pre>
 * blueberry:
 *   postgres:
 *     host: localhost          # where the database is, from the machine of Blueberry (a published Docker port, not the address inside the cluster)
 *     port: 5432
 *     database: camunda
 *     username: camunda
 *     password: ...
 *     localDirectory: /backups/postgres     # pg_dump writes here, the file is then moved into the container
 *     storageDirectoryInContainer: postgres   # the folder of the container
 *     # pgDump: /usr/bin/pg_dump      (default: pg_dump, in the PATH)
 *     # pgRestore: /usr/bin/pg_restore
 * </pre>
 * The password is given to the programs by the environment variable PGPASSWORD, never in the command line.
 */
@Component
public class PostgresConnect implements SecondaryStorageInt {
    public static final String NAME = "Postgres";
    static final String FILE_PREFIX = "camunda_";
    static final String FILE_SUFFIX = ".dump";
    static final String DEFAULT_STORAGE_DIRECTORY = "postgres";
    /**
     * The variables of the cluster which give the user and the password of the secondary storage. The cluster hides them: Blueberry can't read them,
     * the rule Secondary storage only reminds that they must be defined
     */
    public static final String RDBMS_USERNAME_VARIABLE = "CAMUNDA_DATA_SECONDARYSTORAGE_RDBMS_USERNAME";
    public static final String RDBMS_PASSWORD_VARIABLE = "CAMUNDA_DATA_SECONDARYSTORAGE_RDBMS_PASSWORD";
    private static final Pattern BACKUP_FILE = Pattern.compile("^camunda_(\\d+)\\.dump$");
    /**
     * Names given to the programs as arguments: no space, and never an option (-x)
     */
    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_.@-]*");
    private static final int MAX_OUTPUT = 4000;
    /**
     * The version of the server is asked at most once a minute: the dashboard asks it often
     */
    private static final long VERSION_CACHE_MILLIS = 60_000;
    private final Logger logger = LoggerFactory.getLogger(PostgresConnect.class);
    private final OrchestrationParameter orchestrationParameter;
    private final Map<Long, CompletableFuture<Void>> runningBackups = new ConcurrentHashMap<>();
    // The connection information of pg_dump and pg_restore: blueberry.secondarystorage.postgres.* only, never the cluster. The JDBC url of the cluster
    // (jdbc:postgresql://postgres-secondary:5432/...) is an address INSIDE the cluster, Blueberry runs the tools from its own machine.
    @Value("${blueberry.secondarystorage.postgres.host:localhost}")
    private String host;
    @Value("${blueberry.secondarystorage.postgres.port:5432}")
    private int port;
    @Value("${blueberry.secondarystorage.postgres.database:}")
    private String database;
    @Value("${blueberry.secondarystorage.postgres.username:}")
    private String username;
    @Value("${blueberry.secondarystorage.postgres.password:}")
    private String password;
    // where pg_dump writes (and pg_restore reads): a directory of this machine. The file is moved into the container right after
    @Value("${blueberry.secondarystorage.postgres.localDirectory:}")
    private String localDirectory;
    // the folder of the container where the dump files are kept
    @Value("${blueberry.secondarystorage.postgres.storageDirectoryInContainer:postgres}")
    private String storageDirectory = DEFAULT_STORAGE_DIRECTORY;
    // true: the dump is moved into the container; false: it stays in localDirectory
    @Value("${blueberry.secondarystorage.postgres.moveInContainer:true}")
    private boolean moveInContainer = true;
    // field injection: the constructor stays the one the tests use
    @Autowired(required = false)
    private SecondaryStorageContainer secondaryStorageContainer;
    @Value("${blueberry.secondarystorage.postgres.pgDump:pg_dump}")
    private String pgDump;
    @Value("${blueberry.secondarystorage.postgres.pgRestore:pg_restore}")
    private String pgRestore;
    private String databaseVersion = "";
    /**
     * The version of the server, kept by the last checkConnection(): checkTools() compares the tools with it. Null: not checked yet,
     * empty: the connection failed
     */
    private volatile String connectionVersion = null;
    private long databaseVersionTime = 0;

    public PostgresConnect(OrchestrationParameter orchestrationParameter) {
        this.orchestrationParameter = orchestrationParameter;
    }

    static Long parseBackupId(String fileName) {
        if (fileName == null) {
            return null;
        }
        Matcher matcher = BACKUP_FILE.matcher(fileName);
        return matcher.matches() ? Long.parseLong(matcher.group(1)) : null;
    }

    /* ******************************************************************** */
    /*  The connection information: blueberry.secondarystorage.postgres.*, never the cluster   */
    /* ******************************************************************** */
    // pg_dump and pg_restore are run by Blueberry, from its own machine. The JDBC url of the cluster
    // (jdbc:postgresql://postgres-secondary:5432/...) is an address INSIDE the cluster: it is not used.

    /**
     * The major version in a text: "pg_dump (PostgreSQL) 17.4" gives "17", "15.8 (Debian 15.8-1)" gives "15". Empty if there is none.
     * From the version 10 the major version is the first number ("9.6" has a major 9.6 before 10, not handled here)
     */
    static String majorVersion(String text) {
        if (text == null) {
            return "";
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(\\d+)(?:\\.\\d+)*").matcher(text);
        return matcher.find() ? matcher.group(1) : "";
    }

    private String host() {
        return host == null || host.isBlank() ? "localhost" : host.trim();
    }

    private int port() {
        return port > 0 ? port : 5432;
    }

    private String dbName() {
        return database == null ? "" : database.trim();
    }

    private String user() {
        return username == null ? "" : username.trim();
    }

    private String secret() {
        return password == null ? "" : password;
    }

    /**
     * The JDBC url built from blueberry.secondarystorage.postgres.*. Used to ask the version of the server, pg_dump does not use it
     */
    private String jdbcUrl() {
        return "jdbc:postgresql://" + host() + ":" + port() + "/" + dbName();
    }

    /**
     * One verification for each parameter of blueberry.secondarystorage.postgres.* that pg_dump and pg_restore need, then a real connection with them:
     * <ul>
     *   <li>host, port: where the server is, from the machine of Blueberry (default localhost, 5432)</li>
     *   <li>database, username: required</li>
     *   <li>password: given to the tools in PGPASSWORD. Optional: the server may accept the user without it (trust, .pgpass)</li>
     *   <li>localDirectory: where pg_dump writes the file, required; storageDirectoryInContainer: the folder of the container where it is kept</li>
     *   <li>the connection: login with these values, and the version of the server</li>
     * </ul>
     */
    @Override
    public List<Check> checkEnvironment() {
        List<Check> checks = new ArrayList<>();
        boolean hostSet = host != null && !host.isBlank();
        checks.add(new Check(true, "PostgreSQL host: [" + host() + "]" + (hostSet ? " (blueberry.secondarystorage.postgres.host)" : " (default, blueberry.secondarystorage.postgres.host is not set)"),
                "blueberry.secondarystorage.postgres.host", ""));
        checks.add(new Check(true, "PostgreSQL port: [" + port() + "]" + (port > 0 ? " (blueberry.secondarystorage.postgres.port)" : " (default, blueberry.secondarystorage.postgres.port is not set)"),
                "blueberry.secondarystorage.postgres.port", ""));
        checks.add(dbName().isEmpty()
                ? new Check(false, "PostgreSQL database is not set", "blueberry.secondarystorage.postgres.database",
                "Set blueberry.secondarystorage.postgres.database: the database pg_dump saves (the cluster's own is in its JDBC url, for example camunda_secondary).")
                : new Check(true, "PostgreSQL database: [" + dbName() + "] (blueberry.secondarystorage.postgres.database)", "blueberry.secondarystorage.postgres.database", ""));
        checks.add(user().isEmpty()
                ? new Check(false, "PostgreSQL user is not set", "blueberry.secondarystorage.postgres.username",
                "Set blueberry.secondarystorage.postgres.username: the cluster hides its own user, Blueberry can't read it.")
                : new Check(true, "PostgreSQL user: [" + user() + "] (blueberry.secondarystorage.postgres.username)", "blueberry.secondarystorage.postgres.username", ""));
        checks.add(secret().isEmpty()
                ? new Check(true, "PostgreSQL password is not set (blueberry.secondarystorage.postgres.password): the server must accept the user without a password (trust, or a .pgpass file)",
                "blueberry.secondarystorage.postgres.password", "")
                : new Check(true, "PostgreSQL password is set (blueberry.secondarystorage.postgres.password, value hidden)", "blueberry.secondarystorage.postgres.password", ""));
        checks.add(checkBackupDirectory());
        checks.add(!moveInContainer
                ? new Check(true, "PostgreSQL dumps stay in the local directory (blueberry.secondarystorage.postgres.moveInContainer is false)",
                "blueberry.secondarystorage.postgres.moveInContainer", "")
                : storageFolder().isEmpty()
                ? new Check(false, "PostgreSQL storage directory is not set", "blueberry.secondarystorage.postgres.storageDirectoryInContainer",
                "Set blueberry.secondarystorage.postgres.storageDirectoryInContainer: the folder of the container where the dump files are kept (default postgres).")
                : new Check(true, "PostgreSQL storage directory (folder of the container): [" + storageFolder() + "] (blueberry.secondarystorage.postgres.storageDirectoryInContainer)",
                "blueberry.secondarystorage.postgres.storageDirectoryInContainer", ""));
        Check connection = checkConnection();
        if (connection != null) {
            checks.add(connection);
        }
        return checks;
    }

    private Check checkBackupDirectory() {
        String command = "blueberry.secondarystorage.postgres.localDirectory";
        if (localDirectory == null || localDirectory.isBlank()) {
            return new Check(false, "PostgreSQL backup directory is not set", command,
                    "Set blueberry.secondarystorage.postgres.localDirectory: a directory of the machine where Blueberry runs, where pg_dump writes the file before it is moved into the container.");
        }
        try {
            Path directory = Path.of(localDirectory.trim());
            if (Files.isDirectory(directory)) {
                return Files.isWritable(directory)
                        ? new Check(true, "PostgreSQL backup directory [" + directory + "] exists and is writable", command, "")
                        : new Check(false, "PostgreSQL backup directory [" + directory + "] is not writable", command, "Blueberry can't write the dump files in it.");
            }
            if (Files.exists(directory)) {
                return new Check(false, "PostgreSQL backup directory [" + directory + "] is not a directory", command, "");
            }
            // It does not exist: Blueberry creates it at the first backup, if the first parent which exists is writable
            Path parent = directory.toAbsolutePath().getParent();
            while (parent != null && !Files.exists(parent)) {
                parent = parent.getParent();
            }
            return parent != null && Files.isWritable(parent)
                    ? new Check(true, "PostgreSQL backup directory [" + directory + "] does not exist yet: Blueberry creates it at the first backup", command, "")
                    : new Check(false, "PostgreSQL backup directory [" + directory + "] does not exist and can't be created", command, "No parent directory is writable.");
        } catch (java.nio.file.InvalidPathException e) {
            return new Check(false, "PostgreSQL backup directory is not a valid path: [" + localDirectory + "]", command, e.getMessage());
        }
    }

    /**
     * Login with blueberry.secondarystorage.postgres.*: the proof that the host, the port, the database, the user and the password work together.
     *
     * @return null if the information is not complete (the verifications above say what is missing)
     */
    private Check checkConnection() {
        if (dbName().isEmpty() || user().isEmpty()) {
            return null;
        }
        String where = host() + ":" + port() + "/" + dbName() + " as [" + user() + "]";
        try {
            java.sql.DriverManager.setLoginTimeout(3);
            try (java.sql.Connection connection = java.sql.DriverManager.getConnection(jdbcUrl(), user(), secret())) {
                connectionVersion = connection.getMetaData().getDatabaseProductVersion();
                return new Check(true, "Connect to PostgreSQL " + where + ": version [" + connectionVersion + "]", jdbcUrl(), "");
            }
        } catch (java.sql.SQLException e) {
            connectionVersion = "";
            return new Check(false, "Can't connect to PostgreSQL " + where, jdbcUrl(),
                    e.getMessage() + ". From the machine of Blueberry, the host and the port are the ones the database publishes (a Docker port), "
                            + "not the address the cluster uses.");
        }
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public List<String> getAliases() {
        return List.of("postgresql", "pg");
    }

    /* ******************************************************************** */
    /*  Backup                                                              */
    /* ******************************************************************** */

    /**
     * Active when PostgreSQL is the secondary storage of the cluster
     */
    @Override
    public boolean isActive() {
        String value = SecondaryStorageFactory.normalize(orchestrationParameter.getSecondaryStorageName());
        return value.equals(SecondaryStorageFactory.normalize(NAME)) || value.equals("postgresql");
    }

    @Override
    public BackupConnectInt.COMPONENT getComponent() {
        return BackupConnectInt.COMPONENT.SECONDARYSTORAGE;
    }

    /* ******************************************************************** */
    /*  List                                                                */
    /* ******************************************************************** */

    /**
     * Start pg_dump in a thread. waitBackup waits for its end.
     */
    @Override
    public BackupOperation backup(Long backupId, OperationLog operationLog) throws BackupException {
        BackupOperation backupOperation = new BackupOperation();
        String problem = checkConfiguration();
        if (problem != null) {
            backupOperation.status = 400;
            backupOperation.title = "PostgreSQL is not configured";
            backupOperation.message = problem;
            return backupOperation;
        }
        Path target = backupFile(backupId);
        Path partial = target.resolveSibling(target.getFileName() + ".part");
        List<String> command = backupCommand(partial);
        operationLog.info(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, "Start the PostgreSQL backup: " + String.join(" ", command));
        runningBackups.put(backupId, CompletableFuture.runAsync(() -> {
            try {
                Files.createDirectories(target.getParent());
                run(command);
                // The local file is complete
                Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING);
                // then it is moved into the container: copied, and deleted here only when the copy is done. The file appears in the list of the
                // backups when it is in the container. If the copy fails the local file stays, nothing is lost.
                if (moveInContainer) {
                    Container container = secondaryStorageContainer().get();
                    container.copyTo(target.toFile(), storageFolder(), target.getFileName().toString());
                    Files.deleteIfExists(target);
                }
            } catch (IOException | InterruptedException e) {
                try {
                    Files.deleteIfExists(partial);
                } catch (IOException ignored) {
                    // nothing more to do
                }
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                throw new IllegalStateException(e.getMessage(), e);
            }
        }));
        backupOperation.status = 202;
        return backupOperation;
    }

    @Override
    public BackupOperation waitBackup(Long backupId, OperationLog operationLog) throws BackupException {
        BackupOperation backupOperation = new BackupOperation();
        CompletableFuture<Void> future = runningBackups.remove(backupId);
        if (future == null) {
            backupOperation.status = 500;
            backupOperation.title = "No PostgreSQL backup in progress for " + backupId;
            return backupOperation;
        }
        try {
            future.get();
            operationLog.info(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, "PostgreSQL backup " + backupId + " completed: " + backupFile(backupId));
            backupOperation.status = 200;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            backupOperation.status = 500;
            backupOperation.title = "PostgreSQL backup interrupted";
        } catch (ExecutionException e) {
            backupOperation.status = 500;
            backupOperation.title = "PostgreSQL backup " + backupId + " failed";
            backupOperation.message = e.getCause() == null ? e.getMessage() : e.getCause().getMessage();
            operationLog.error(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, backupOperation.title + ": " + backupOperation.message);
        }
        return backupOperation;
    }

    /* ******************************************************************** */
    /*  Restore                                                             */
    /* ******************************************************************** */

    /**
     * The files camunda_{backupId}.dump of the backup directory
     */
    @Override
    public List<BackupInfo> getListBackups() throws OperationException {
        List<BackupInfo> listBackups = new ArrayList<>();
        if (!isActive() || (moveInContainer && storageFolder().isEmpty())) {
            return listBackups;
        }
        // The container does not answer (or is not configured): the error is visible, an empty list would say "no backup"
        try {
            for (ContainerFile file : filesOfBackups()) {
                Long backupId = parseBackupId(file.name());
                if (backupId == null) {
                    continue;
                }
                BackupInfo backupInfo = new BackupInfo();
                backupInfo.backupId = backupId;
                backupInfo.components.add(BackupConnectInt.COMPONENT.SECONDARYSTORAGE);
                backupInfo.status = BackupInfo.Status.COMPLETED;
                backupInfo.backupTime = LocalDateTime.ofInstant(file.lastModified() == null ? Instant.EPOCH : file.lastModified(), java.time.ZoneOffset.UTC);
                listBackups.add(backupInfo);
            }
        } catch (IOException | RuntimeException e) {
            throw OperationException.getInstanceFromCode(OperationException.BLUEBERRYERRORCODE.BACKUP_LIST, "Can't read the PostgreSQL backups",
                    (moveInContainer ? "Folder [" + storageFolder() + "] of the container: " : "Directory [" + localDirectory + "]: ") + e.getMessage());
        }
        return listBackups;
    }

    /**
     * The files of the backups: in the folder of the container, or (moveInContainer false) in localDirectory
     */
    private List<ContainerFile> filesOfBackups() throws IOException {
        if (moveInContainer) {
            return secondaryStorageContainer().get().getListBackup(storageFolder());
        }
        List<ContainerFile> files = new ArrayList<>();
        Path directory = Path.of(localDirectory.trim());
        if (!Files.isDirectory(directory)) {
            return files;
        }
        try (java.util.stream.Stream<Path> stream = Files.list(directory)) {
            for (Path path : stream.filter(Files::isRegularFile).toList()) {
                files.add(new ContainerFile(path.getFileName().toString(), Files.getLastModifiedTime(path).toInstant(), Files.size(path)));
            }
        }
        return files;
    }

    @Override
    public String getUrlListBackup() {
        return moveInContainer ? storageFolder() : (localDirectory == null ? "" : localDirectory.trim());
    }

    @Override
    public Boolean getMoveInContainerSetting() {
        return moveInContainer;
    }

    @Override
    public boolean isMoveInContainer() {
        return moveInContainer;
    }

    /**
     * The folder of the container, null when the files stay in localDirectory (no folder to check in the container)
     */
    @Override
    public String getStorageDirectory() {
        return moveInContainer ? storageFolder() : null;
    }

    /**
     * The folder of the container: secondarystorage.postgres.storageDirectoryInContainer
     */
    String storageFolder() {
        return storageDirectory == null ? "" : storageDirectory.trim();
    }

    private SecondaryStorageContainer secondaryStorageContainer() throws IOException {
        if (secondaryStorageContainer == null) {
            throw new IOException("The container of the backups is not available");
        }
        return secondaryStorageContainer;
    }

    @Override
    public boolean isDatabase() {
        return true;
    }

    @Override
    public boolean supportsRestore() {
        return true;
    }

    /* ******************************************************************** */
    /*  Commands                                                            */
    /* ******************************************************************** */

    /**
     * The backup file exists
     */
    @Override
    public void checkRestorable(long backupId, OperationLog operationLog) throws OperationException {
        String problem = checkConfiguration();
        if (problem != null) {
            throw new OperationException(OperationException.BLUEBERRYERRORCODE.CHECK, 400, "PostgreSQL is not configured", problem);
        }
        String name = backupFile(backupId).getFileName().toString();
        boolean found;
        try {
            found = filesOfBackups().stream().anyMatch(f -> name.equals(f.name()));
        } catch (IOException | RuntimeException e) {
            throw new OperationException(OperationException.BLUEBERRYERRORCODE.CHECK, 500, "PostgreSQL backup not readable",
                    "Folder [" + storageFolder() + "] of the container: " + e.getMessage());
        }
        if (!found) {
            throw new OperationException(OperationException.BLUEBERRYERRORCODE.CHECK, 404, "PostgreSQL backup not found",
                    "The file " + name + " does not exist in the folder [" + storageFolder() + "] of the container.");
        }
        operationLog.info(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, "PostgreSQL backup file: " + name + (moveInContainer
                ? " in the folder [" + storageFolder() + "] of the container" : " in the directory [" + localDirectory + "]"));
    }

    /**
     * Restore the database from the backup with pg_restore. DESTRUCTIVE: the objects of the dump replace the objects of the
     * database (--clean). It is done in one transaction: when it fails, the database is unchanged.
     */
    @Override
    public void restore(long backupId, OperationLog operationLog) throws OperationException {
        checkRestorable(backupId, operationLog);
        Path file = backupFile(backupId);
        // 1. copy the file from the container to the local directory (moveInContainer false: it is already there)
        if (moveInContainer) {
            try {
                Files.createDirectories(file.getParent());
                secondaryStorageContainer().get().copyFrom(storageFolder(), file.getFileName().toString(), file.toFile());
            } catch (IOException | RuntimeException e) {
                throw new OperationException(OperationException.BLUEBERRYERRORCODE.CHECK, 500, "PostgreSQL backup not copied from the container",
                        "Copy of " + file.getFileName() + " from the folder [" + storageFolder() + "] of the container to " + file.getParent() + ": " + e.getMessage());
            }
            operationLog.info(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, "PostgreSQL backup " + backupId + " copied from the container to " + file);
        }
        // 2. pg_restore, then the local copy is not needed anymore
        List<String> command = restoreCommand(file);
        operationLog.info(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, "Restore PostgreSQL: " + String.join(" ", command));
        try {
            run(command);
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new OperationException(OperationException.BLUEBERRYERRORCODE.CHECK, 500, "PostgreSQL restore failed",
                    "Restore of [" + dbName() + "] from backup " + backupId + ": " + e.getMessage());
        } finally {
            // the local copy is deleted only when it was copied from the container: otherwise it is the backup itself
            if (moveInContainer) {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException e) {
                    logger.warn("Local copy {} not deleted: {}", file, e.getMessage());
                }
            }
        }
    }

    /**
     * Delete the dump file in the container, and a local copy if one was left. No file: nothing to delete.
     */
    @Override
    public void deleteBackup(long backupId, OperationLog operationLog) throws OperationException {
        String name = FILE_PREFIX + backupId + FILE_SUFFIX;
        if (moveInContainer && !storageFolder().isEmpty()) {
            try {
                if (secondaryStorageContainer().get().delete(storageFolder(), name)) {
                    operationLog.info(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, "The PostgreSQL backup file " + name + " is deleted from the folder [" + storageFolder() + "] of the container");
                } else {
                    operationLog.info(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, "No PostgreSQL backup file " + name + " in the container: nothing to delete");
                }
            } catch (IOException | RuntimeException e) {
                throw new OperationException(OperationException.BLUEBERRYERRORCODE.CHECK, 500, "PostgreSQL backup not deleted",
                        "The file " + name + " can't be deleted from the folder [" + storageFolder() + "] of the container: " + e.getMessage());
            }
        }
        if (localDirectory != null && !localDirectory.isBlank()) {
            try {
                Files.deleteIfExists(backupFile(backupId));
            } catch (IOException e) {
                throw new OperationException(OperationException.BLUEBERRYERRORCODE.CHECK, 500, "PostgreSQL backup not deleted",
                        "The local file " + backupFile(backupId) + " can't be deleted: " + e.getMessage());
            }
        }
    }

    /**
     * The local file: in localDirectory, where pg_dump writes and pg_restore reads
     */
    Path backupFile(long backupId) {
        return Path.of(localDirectory, FILE_PREFIX + backupId + FILE_SUFFIX);
    }

    /**
     * pg_dump -h host -p port -U user -d database --format=custom --no-owner -f file
     */
    List<String> backupCommand(Path file) {
        List<String> command = new ArrayList<>();
        command.add(pgDump);
        addConnection(command);
        command.add("--format=custom");
        command.add("--no-owner");
        command.add("--file=" + file);
        return command;
    }

    /**
     * pg_restore -h host -p port -U user -d database --clean --if-exists --no-owner --single-transaction file
     */
    List<String> restoreCommand(Path file) {
        List<String> command = new ArrayList<>();
        command.add(pgRestore);
        addConnection(command);
        command.add("--clean");
        command.add("--if-exists");
        command.add("--no-owner");
        command.add("--single-transaction");
        command.add(file.toString());
        return command;
    }

    /**
     * pg_dump --version and pg_restore --version: one check for each tool. The command is blueberry.secondarystorage.postgres.pgDump / pgRestore,
     * else the name of the tool, searched in the PATH.
     */
    @Override
    public List<Check> checkTools() {
        if (connectionVersion == null) {
            // the connection was not checked yet: it gives the version of the server
            checkConnection();
        }
        return List.of(checkTool("pg_dump", pgDump, "blueberry.secondarystorage.postgres.pgDump"), checkTool("pg_restore", pgRestore, "blueberry.secondarystorage.postgres.pgRestore"));
    }

    private Check checkTool(String name, String command, String property) {
        String executable = command == null || command.isBlank() ? name : command.trim();
        String display = executable + " --version";
        try {
            ProcessBuilder builder = new ProcessBuilder(List.of(executable, "--version"));
            builder.redirectErrorStream(true);
            Process process = builder.start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (!process.waitFor(15, java.util.concurrent.TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return new Check(false, "Tool " + name + " does not answer", display, "Timeout after 15 seconds");
            }
            if (process.exitValue() != 0) {
                return new Check(false, "Tool " + name + " fails", display, "Exit " + process.exitValue() + ": " + output);
            }
            // The tool must be the version of the server: pg_dump and pg_restore of another major version fail (for example the
            // parameter transaction_timeout of a version 17 dump is unknown to a server 16)
            String serverMajor = majorVersion(connectionVersion);
            String toolMajor = majorVersion(output);
            if (!serverMajor.isEmpty() && !toolMajor.isEmpty() && !serverMajor.equals(toolMajor)) {
                return new Check(false, "Tool " + name + " version [" + output + "] is not the version of the PostgreSQL server [" + connectionVersion + "]", display,
                        "The tool is version " + toolMajor + ", the server is version " + serverMajor + ". Install the PostgreSQL " + serverMajor
                                + " client tools, or use a server " + toolMajor + ", then set " + property + " to the right tool.");
            }
            return new Check(true, "Tool " + name + " is reachable, version: " + output
                    + (serverMajor.isEmpty() ? "" : " (same version as the PostgreSQL server [" + connectionVersion + "])"), display, "");
        } catch (IOException e) {
            return new Check(false, "Tool " + name + " is not reachable", display,
                    "Can't run [" + executable + "]: " + e.getMessage() + ". Install the PostgreSQL client tools and add their folder to the PATH, "
                            + "or set " + property + " to the full path of the tool.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Check(false, "Tool " + name + " interrupted", display, "Interrupted");
        }
    }

    /**
     * The version of the PostgreSQL server (JDBC, blueberry.secondarystorage.postgres.*), empty if the database does not answer
     */
    @Override
    public synchronized String getDatabaseVersion() {
        if (System.currentTimeMillis() - databaseVersionTime < VERSION_CACHE_MILLIS) {
            return databaseVersion;
        }
        String version = "";
        if (!host().isBlank() && !dbName().isBlank()) {
            try {
                java.sql.DriverManager.setLoginTimeout(3);
                try (java.sql.Connection connection = java.sql.DriverManager.getConnection("jdbc:postgresql://" + host() + ":" + port() + "/" + dbName(), user(), secret())) {
                    version = connection.getMetaData().getDatabaseProductVersion();
                }
            } catch (java.sql.SQLException e) {
                logger.debug("Can't read the version of the PostgreSQL server: {}", e.getMessage());
            }
        }
        databaseVersion = version == null ? "" : version;
        databaseVersionTime = System.currentTimeMillis();
        return databaseVersion;
    }

    @Override
    public PingStatus ping() {
        if (host().isBlank()) {
            return PingStatus.NOT_CONNECTED;
        }
        // a TCP connection to the server: no tool or password needed
        try (java.net.Socket socket = new java.net.Socket()) {
            socket.connect(new java.net.InetSocketAddress(host(), port()), 3000);
            return PingStatus.CONNECTED;
        } catch (IOException e) {
            logger.debug("Postgres ping {}:{} failed: {}", host(), port(), e.getMessage());
            return PingStatus.NOT_CONNECTED;
        }
    }

    private void addConnection(List<String> command) {
        command.add("--host=" + host());
        command.add("--port=" + port());
        command.add("--username=" + user());
        command.add("--dbname=" + dbName());
        // The password is in the environment (PGPASSWORD), not here
        command.add("--no-password");
    }

    /**
     * @return null if the configuration is complete, else what is missing
     */
    String checkConfiguration() {
        if (!SAFE_NAME.matcher(dbName()).matches()) {
            return "blueberry.secondarystorage.postgres.database is not set, or is not a simple name: [" + dbName() + "]";
        }
        if (!SAFE_NAME.matcher(user()).matches()) {
            return "blueberry.secondarystorage.postgres.username is not set, or is not a simple name: [" + user() + "]";
        }
        if (!SAFE_NAME.matcher(host()).matches()) {
            return "blueberry.secondarystorage.postgres.host is not a simple name: [" + host() + "]";
        }
        if (localDirectory == null || localDirectory.isBlank()) {
            return "blueberry.secondarystorage.postgres.localDirectory is not set (a directory of the machine where Blueberry runs)";
        }
        if (moveInContainer && storageFolder().isEmpty()) {
            return "blueberry.secondarystorage.postgres.storageDirectoryInContainer is not set (the folder of the container where the dump files are kept)";
        }
        return null;
    }

    /**
     * Run a program, wait for its end. The output is kept for the message of the error.
     */
    private void run(List<String> command) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        if (!secret().isEmpty()) {
            builder.environment().put("PGPASSWORD", secret());
        }
        Process process;
        try {
            process = builder.start();
        } catch (IOException e) {
            throw new IOException("Can't run [" + command.get(0) + "]. Install the PostgreSQL client (pg_dump, pg_restore) where Blueberry runs, "
                    + "or set blueberry.secondarystorage.postgres.pgDump and blueberry.secondarystorage.postgres.pgRestore. " + e.getMessage(), e);
        }
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();
        if (exit != 0) {
            String shortOutput = output.length() > MAX_OUTPUT ? output.substring(0, MAX_OUTPUT) + "..." : output;
            logger.error("{} exit {}: {}", command.get(0), exit, shortOutput);
            throw new IOException(command.get(0) + " exit code " + exit + ": " + shortOutput.trim());
        }
    }
}



