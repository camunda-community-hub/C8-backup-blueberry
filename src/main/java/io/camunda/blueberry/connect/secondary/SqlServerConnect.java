package io.camunda.blueberry.connect.secondary;

import io.camunda.blueberry.connect.BackupConnectInt;
import io.camunda.blueberry.connect.BackupInfo;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.regex.Pattern;

/**
 * Secondary storage: Microsoft SQL Server (Camunda RDBMS secondary storage).
 * <p>
 * Camunda gives no API for the backup of the database: "You are responsible for backing up the RDBMS using your
 * database vendor's native tools". SQL Server has them in T-SQL, so the whole cycle is done through JDBC:
 * <ul>
 *   <li>start a backup: BACKUP DATABASE ... TO DISK/URL (a native full backup, named camunda_{backupId})</li>
 *   <li>list the backups: the history of msdb (msdb.dbo.backupset)</li>
 *   <li>restore: RESTORE DATABASE ... (method {@link #restore(long, OperationLog)}, called by the restore of the cluster)</li>
 * </ul>
 * The file is written by the SQL Server itself: backupPath is a path on the server (for example /var/opt/mssql/backup)
 * or an URL (https://account.blob.core.windows.net/container, with a credential created on the server).
 * <p>
 * Configuration:
 * <pre>
 * blueberry:
 *   secondaryStorage: sqlserver
 *   sqlserver:
 *     url: jdbc:sqlserver://host:1433;encrypt=true;trustServerCertificate=true
 *     username: sa
 *     password: ...
 *     database: camunda
 *     backupPath: /var/opt/mssql/backup
 * </pre>
 * The JDBC driver (com.microsoft.sqlserver:mssql-jdbc) must be in the class path.
 */
@Component
public class SqlServerConnect implements SecondaryStorageInt {
    public static final String NAME = "SqlServer";
    /**
     * The name of the backup in SQL Server: camunda_{backupId}
     */
    static final String BACKUP_NAME_PREFIX = "camunda_";
    private static final Pattern SAFE_DATABASE_NAME = Pattern.compile("[A-Za-z0-9_\\-]+");
    private static final long VERSION_CACHE_MILLIS = 60_000;
    private final Logger logger = LoggerFactory.getLogger(SqlServerConnect.class);
    private final OrchestrationParameter orchestrationParameter;
    private final Map<Long, CompletableFuture<Void>> runningBackups = new ConcurrentHashMap<>();
    @Value("${blueberry.secondarystorage.sqlserver.url:}")
    private String url;
    @Value("${blueberry.secondarystorage.sqlserver.username:}")
    private String username;
    @Value("${blueberry.secondarystorage.sqlserver.password:}")
    private String password;
    @Value("${blueberry.secondarystorage.sqlserver.database:}")
    private String database;
    @Value("${blueberry.secondarystorage.sqlserver.backupPath:}")
    private String backupPath;
    // The directory of THIS machine where the file written by SQL Server (backupPath, on the server) is visible: a shared volume or a mounted share.
    // Set: the file is moved into the container after the backup, and copied back before the restore. Empty: the file stays where SQL Server wrote it.
    @Value("${blueberry.secondarystorage.sqlserver.localDirectory:}")
    private String localDirectory;
    // the folder of the container where the backup files are kept (used when localDirectory is set)
    // true (default): with localDirectory, the file is moved into the container; false: it stays in backupPath, on the SQL Server
    @Value("${blueberry.secondarystorage.sqlserver.moveInContainer:true}")
    private boolean moveInContainer = true;
    @Value("${blueberry.secondarystorage.sqlserver.storageDirectory:sqlserver}")
    private String storageDirectory = "sqlserver";
    @Autowired(required = false)
    private SecondaryStorageContainer secondaryStorageContainer;
    private String databaseVersion = "";
    private long databaseVersionTime = 0;

    public SqlServerConnect(OrchestrationParameter orchestrationParameter) {
        this.orchestrationParameter = orchestrationParameter;
    }

    /* ******************************************************************** */
    /*  Backup                                                              */
    /* ******************************************************************** */

    static Long parseBackupId(String backupName) {
        if (backupName == null || !backupName.startsWith(BACKUP_NAME_PREFIX)) {
            return null;
        }
        try {
            return Long.parseLong(backupName.substring(BACKUP_NAME_PREFIX.length()));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Override
    public String getName() {
        return NAME;
    }

    /* ******************************************************************** */
    /*  List                                                                */
    /* ******************************************************************** */

    /**
     * Active when SQL Server is the secondary storage of the cluster
     */
    @Override
    public boolean isActive() {
        return SecondaryStorageFactory.normalize(orchestrationParameter.getSecondaryStorageName())
                .equals(SecondaryStorageFactory.normalize(NAME));
    }

    @Override
    public BackupConnectInt.COMPONENT getComponent() {
        return BackupConnectInt.COMPONENT.SECONDARYSTORAGE;
    }

    /* ******************************************************************** */
    /*  Restore                                                             */
    /* ******************************************************************** */

    /**
     * Start the backup: BACKUP DATABASE runs in the SQL Server while the connection is open, so it is executed in a
     * thread. waitBackup waits for its end.
     */
    @Override
    public BackupOperation backup(Long backupId, OperationLog operationLog) throws BackupException {
        BackupOperation backupOperation = new BackupOperation();
        String problem = checkConfiguration();
        if (problem != null) {
            backupOperation.status = 400;
            backupOperation.title = "SQL Server is not configured";
            backupOperation.message = problem;
            return backupOperation;
        }
        String sql = backupStatement(backupId);
        operationLog.info(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, "Start the SQL Server backup: " + sql);
        runningBackups.put(backupId, CompletableFuture.runAsync(() -> {
            try (Connection connection = connect(); Statement statement = connection.createStatement()) {
                statement.setQueryTimeout(0); // a backup is long
                statement.execute(sql);
                // SQL Server wrote the file in backupPath: it is moved into the container, deleted here only when the copy is done
                if (usesContainer()) {
                    Path file = localFile(backupId);
                    if (!Files.isRegularFile(file)) {
                        throw new IOException("The backup file " + file + " is not visible from Blueberry: localDirectory must be the directory of Blueberry where backupPath ["
                                + backupPath + "] of the SQL Server is visible");
                    }
                    secondaryStorageContainer().get().copyTo(file.toFile(), storageFolder(), file.getFileName().toString());
                    Files.deleteIfExists(file);
                }
            } catch (SQLException | IOException e) {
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
            backupOperation.title = "No SQL Server backup in progress for " + backupId;
            return backupOperation;
        }
        try {
            future.get();
            operationLog.info(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, "SQL Server backup " + backupId + " completed");
            backupOperation.status = 200;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            backupOperation.status = 500;
            backupOperation.title = "SQL Server backup interrupted";
        } catch (ExecutionException e) {
            backupOperation.status = 500;
            backupOperation.title = "SQL Server backup " + backupId + " failed";
            backupOperation.message = e.getCause() == null ? e.getMessage() : e.getCause().getMessage();
            operationLog.error(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, backupOperation.title + ": " + backupOperation.message);
        }
        return backupOperation;
    }

    /**
     * The backups made by Blueberry: the history of msdb, the backups named camunda_{backupId}
     */
    @Override
    public List<BackupInfo> getListBackups() throws OperationException {
        List<BackupInfo> listBackups = new ArrayList<>();
        if (!isActive() || checkConfiguration() != null) {
            return listBackups;
        }
        if (usesContainer()) {
            return listFromContainer();
        }
        String sql = "SELECT name, backup_start_date, backup_finish_date FROM msdb.dbo.backupset "
                + "WHERE database_name = ? AND type = 'D' AND name LIKE 'camunda[_]%' ORDER BY backup_set_id";
        try (Connection connection = connect(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, database);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    String name = resultSet.getString("name");
                    Long backupId = parseBackupId(name);
                    if (backupId == null) {
                        continue;
                    }
                    BackupInfo backupInfo = new BackupInfo();
                    backupInfo.backupId = backupId;
                    backupInfo.components.add(BackupConnectInt.COMPONENT.SECONDARYSTORAGE);
                    // a row in the history is written when the backup is finished
                    backupInfo.status = BackupInfo.Status.COMPLETED;
                    Timestamp start = resultSet.getTimestamp("backup_start_date");
                    if (start != null) {
                        backupInfo.backupTime = start.toLocalDateTime();
                    }
                    listBackups.add(backupInfo);
                }
            }
        } catch (SQLException e) {
            throw OperationException.getInstanceFromCode(OperationException.BLUEBERRYERRORCODE.BACKUP_LIST, "No Connection to SQL Server",
                    "Can't read the backup history of [" + database + "]: " + e.getMessage());
        }
        return listBackups;
    }

    @Override
    public String getUrlListBackup() {
        return url;
    }

    @Override
    public List<String> getAliases() {
        return List.of("mssql", "sqlserver2022");
    }

    /* ******************************************************************** */
    /*  The container (localDirectory set)                                  */
    /* ******************************************************************** */

    @Override
    public boolean isDatabase() {
        return true;
    }

    @Override
    public boolean supportsRestore() {
        return true;
    }

    /**
     * The backup is in the history of SQL Server
     */
    @Override
    public void checkRestorable(long backupId, OperationLog operationLog) throws OperationException {
        String problem = checkConfiguration();
        if (problem != null) {
            throw new OperationException(OperationException.BLUEBERRYERRORCODE.CHECK, 400, "SQL Server is not configured", problem);
        }
        boolean found = getListBackups().stream().anyMatch(b -> b.backupId == backupId);
        if (!found) {
            throw new OperationException(OperationException.BLUEBERRYERRORCODE.CHECK, 404, "SQL Server backup not found",
                    usesContainer()
                            ? "The folder [" + storageFolder() + "] of the container has no file " + BACKUP_NAME_PREFIX + backupId + ".bak."
                            : "The history of SQL Server has no backup named " + BACKUP_NAME_PREFIX + backupId + " for the database [" + database + "].");
        }
    }

    /**
     * The backup files are kept in the container when localDirectory is set
     */
    boolean usesContainer() {
        return moveInContainer && localDirectory != null && !localDirectory.isBlank();
    }

    @Override
    public Boolean getMoveInContainerSetting() {
        return moveInContainer;
    }

    @Override
    public boolean isMoveInContainer() {
        return usesContainer();
    }

    String storageFolder() {
        return storageDirectory == null ? "" : storageDirectory.trim();
    }

    @Override
    public String getStorageDirectory() {
        return usesContainer() ? storageFolder() : null;
    }

    private SecondaryStorageContainer secondaryStorageContainer() throws IOException {
        if (secondaryStorageContainer == null) {
            throw new IOException("The container of the backups is not available");
        }
        return secondaryStorageContainer;
    }

    /* ******************************************************************** */
    /*  T-SQL                                                               */
    /* ******************************************************************** */

    /**
     * The file written by SQL Server, as Blueberry sees it
     */
    Path localFile(long backupId) {
        return Path.of(localDirectory.trim(), BACKUP_NAME_PREFIX + backupId + ".bak");
    }

    private List<BackupInfo> listFromContainer() throws OperationException {
        List<BackupInfo> listBackups = new ArrayList<>();
        try {
            for (ContainerFile file : secondaryStorageContainer().get().getListBackup(storageFolder())) {
                String name = file.name();
                if (!name.endsWith(".bak")) {
                    continue;
                }
                Long backupId = parseBackupId(name.substring(0, name.length() - ".bak".length()));
                if (backupId == null) {
                    continue;
                }
                BackupInfo backupInfo = new BackupInfo();
                backupInfo.backupId = backupId;
                backupInfo.components.add(BackupConnectInt.COMPONENT.SECONDARYSTORAGE);
                backupInfo.status = BackupInfo.Status.COMPLETED;
                backupInfo.backupTime = java.time.LocalDateTime.ofInstant(file.lastModified() == null ? java.time.Instant.EPOCH : file.lastModified(), java.time.ZoneOffset.UTC);
                listBackups.add(backupInfo);
            }
        } catch (IOException | RuntimeException e) {
            throw OperationException.getInstanceFromCode(OperationException.BLUEBERRYERRORCODE.BACKUP_LIST, "Can't read the SQL Server backups",
                    "Folder [" + storageFolder() + "] of the container: " + e.getMessage());
        }
        return listBackups;
    }

    /**
     * Blueberry can't delete the backup file: it is on the SQL Server (or in a storage URL). A backup which is not in the history of the
     * SQL Server is not in error: there is nothing to delete.
     */
    @Override
    public void deleteBackup(long backupId, OperationLog operationLog) throws OperationException {
        if (usesContainer()) {
            String name = BACKUP_NAME_PREFIX + backupId + ".bak";
            try {
                boolean deleted = secondaryStorageContainer().get().delete(storageFolder(), name);
                Files.deleteIfExists(localFile(backupId));
                operationLog.info(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, deleted
                        ? "The SQL Server backup file " + name + " is deleted from the folder [" + storageFolder() + "] of the container"
                        : "No SQL Server backup file " + name + " in the container: nothing to delete");
            } catch (IOException | RuntimeException e) {
                throw new OperationException(OperationException.BLUEBERRYERRORCODE.CHECK, 500, "SQL Server backup not deleted",
                        "The file " + name + " can't be deleted from the folder [" + storageFolder() + "] of the container: " + e.getMessage());
            }
            return;
        }
        boolean found = getListBackups().stream().anyMatch(b -> b.backupId == backupId);
        if (!found) {
            operationLog.info(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, "SQL Server has no backup " + BACKUP_NAME_PREFIX + backupId + ": nothing to delete");
            return;
        }
        throw new OperationException(OperationException.BLUEBERRYERRORCODE.CHECK, 501, "SQL Server backup not deleted",
                "Blueberry can't delete the backup " + BACKUP_NAME_PREFIX + backupId + ": the file is on the SQL Server (" + backupSource(backupId)
                        + "). Delete it there.");
    }

    /**
     * Restore the database from the backup. DESTRUCTIVE: the database is replaced (WITH REPLACE), all connections are
     * closed (SINGLE_USER). It is not called by the backup, and the Camunda cluster must be stopped before.
     *
     * @param backupId backup to restore
     * @throws OperationException if the restore fails
     */
    @Override
    public void restore(long backupId, OperationLog operationLog) throws OperationException {
        checkRestorable(backupId, operationLog);
        String problem = checkConfiguration();
        if (problem != null) {
            throw OperationException.getInstanceFromCode(OperationException.BLUEBERRYERRORCODE.BACKUP_LIST, "SQL Server is not configured", problem);
        }
        String source = backupSource(backupId);
        String db = "[" + database + "]";
        // the file is copied from the container where SQL Server reads it (backupPath), the local directory of Blueberry
        if (usesContainer()) {
            Path file = localFile(backupId);
            try {
                Files.createDirectories(file.getParent());
                secondaryStorageContainer().get().copyFrom(storageFolder(), file.getFileName().toString(), file.toFile());
            } catch (IOException | RuntimeException e) {
                throw new OperationException(OperationException.BLUEBERRYERRORCODE.CHECK, 500, "SQL Server backup not copied from the container",
                        "Copy of " + file.getFileName() + " from the folder [" + storageFolder() + "] of the container to " + file.getParent() + ": " + e.getMessage());
            }
            operationLog.info(BackupConnectInt.COMPONENT.SECONDARYSTORAGE, "SQL Server backup " + backupId + " copied from the container to " + file);
        }
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(0);
            statement.execute("ALTER DATABASE " + db + " SET SINGLE_USER WITH ROLLBACK IMMEDIATE");
            try {
                statement.execute("RESTORE DATABASE " + db + " FROM " + source + " WITH REPLACE, RECOVERY");
            } finally {
                statement.execute("ALTER DATABASE " + db + " SET MULTI_USER");
            }
        } catch (SQLException e) {
            throw OperationException.getInstanceFromCode(OperationException.BLUEBERRYERRORCODE.BACKUP_LIST, "SQL Server restore failed",
                    "Restore of [" + database + "] from backup " + backupId + ": " + e.getMessage());
        } finally {
            if (usesContainer()) {
                try {
                    Files.deleteIfExists(localFile(backupId));
                } catch (IOException e) {
                    logger.warn("Local copy {} not deleted: {}", localFile(backupId), e.getMessage());
                }
            }
        }
    }

    /**
     * BACKUP DATABASE [db] TO DISK = N'path/camunda_12.bak' WITH INIT, CHECKSUM, NAME = N'camunda_12'
     */
    String backupStatement(long backupId) {
        return "BACKUP DATABASE [" + database + "] TO " + backupSource(backupId)
                + " WITH INIT, CHECKSUM, NAME = N'" + BACKUP_NAME_PREFIX + backupId + "'";
    }

    /**
     * DISK = N'/path/camunda_12.bak' or URL = N'https://.../camunda_12.bak'
     */
    String backupSource(long backupId) {
        String base = backupPath.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        String file = base + "/" + BACKUP_NAME_PREFIX + backupId + ".bak";
        String kind = base.toLowerCase(Locale.ROOT).startsWith("http") ? "URL" : "DISK";
        return kind + " = N'" + file.replace("'", "''") + "'";
    }

    /**
     * @return null if the configuration is complete, else what is missing
     */
    String checkConfiguration() {
        if (url == null || url.isBlank()) {
            return "blueberry.secondarystorage.sqlserver.url is not set";
        }
        if (database == null || !SAFE_DATABASE_NAME.matcher(database).matches()) {
            return "blueberry.secondarystorage.sqlserver.database is not set, or is not a simple name (letters, digits, _ and -): [" + database + "]";
        }
        if (backupPath == null || backupPath.isBlank()) {
            return "blueberry.secondarystorage.sqlserver.backupPath is not set (a path on the SQL Server, or an URL)";
        }
        return null;
    }

    /**
     * One verification for each parameter of blueberry.secondarystorage.sqlserver.* that Blueberry needs, then a real connection with them. Blueberry reaches
     * SQL Server from its own machine with these values only, never the ones of the cluster (its JDBC url is an address inside the cluster).
     */
    @Override
    public List<Check> checkEnvironment() {
        List<Check> checks = new ArrayList<>();
        boolean urlSet = url != null && !url.isBlank();
        checks.add(!urlSet
                ? new Check(false, "SQL Server url is not set", "blueberry.secondarystorage.sqlserver.url", "Set blueberry.secondarystorage.sqlserver.url, for example jdbc:sqlserver://localhost:1433;encrypt=true;trustServerCertificate=true")
                : !url.trim().toLowerCase(Locale.ROOT).startsWith("jdbc:sqlserver:")
                ? new Check(false, "SQL Server url is not a SQL Server JDBC url: [" + url + "]", "blueberry.secondarystorage.sqlserver.url", "It must start with jdbc:sqlserver:")
                : new Check(true, "SQL Server url: [" + url.trim() + "] (blueberry.secondarystorage.sqlserver.url)", "blueberry.secondarystorage.sqlserver.url", ""));
        boolean integrated = urlSet && url.toLowerCase(Locale.ROOT).contains("integratedsecurity=true");
        checks.add((username == null || username.isBlank()) && !integrated
                ? new Check(false, "SQL Server user is not set", "blueberry.secondarystorage.sqlserver.username", "Set blueberry.secondarystorage.sqlserver.username (or integratedSecurity=true in the url).")
                : new Check(true, "SQL Server user: [" + (username == null || username.isBlank() ? "integrated security" : username.trim()) + "] (blueberry.secondarystorage.sqlserver.username)", "blueberry.secondarystorage.sqlserver.username", ""));
        checks.add(password == null || password.isEmpty()
                ? new Check(true, "SQL Server password is not set (blueberry.secondarystorage.sqlserver.password)", "blueberry.secondarystorage.sqlserver.password", "")
                : new Check(true, "SQL Server password is set (blueberry.secondarystorage.sqlserver.password, value hidden)", "blueberry.secondarystorage.sqlserver.password", ""));
        checks.add(database == null || !SAFE_DATABASE_NAME.matcher(database).matches()
                ? new Check(false, "SQL Server database is not set, or is not a simple name: [" + database + "]", "blueberry.secondarystorage.sqlserver.database", "Letters, digits, _ and - only.")
                : new Check(true, "SQL Server database: [" + database + "] (blueberry.secondarystorage.sqlserver.database)", "blueberry.secondarystorage.sqlserver.database", ""));
        checks.add(backupPath == null || backupPath.isBlank()
                ? new Check(false, "SQL Server backup path is not set", "blueberry.secondarystorage.sqlserver.backupPath", "A path on the SQL Server (the BACKUP DATABASE statement writes there), or an URL.")
                : new Check(true, "SQL Server backup path: [" + backupPath.trim() + "] (blueberry.secondarystorage.sqlserver.backupPath)", "blueberry.secondarystorage.sqlserver.backupPath", ""));
        if (isMoveInContainer()) {
            // SQL Server writes the file in backupPath, Blueberry moves it into the container: it must read it there (backup), and write there (restore)
            checks.addAll(checkLocalDirectory());
        }
        if (urlSet) {
            try {
                DriverManager.setLoginTimeout(3);
                try (Connection connection = connect()) {
                    checks.add(new Check(true, "Connect to SQL Server: version [" + connection.getMetaData().getDatabaseProductVersion() + "]", url.trim(), ""));
                }
            } catch (SQLException e) {
                checks.add(new Check(false, "Can't connect to SQL Server", url.trim(), e.getMessage()));
            }
        }
        return checks;
    }

    /**
     * The files are moved into the container: localDirectory is the folder where Blueberry sees the backupPath of the SQL Server.
     * Check 1: Blueberry can read it (to copy the backup file into the container). Check 2: it can write in it (the restore copies the file back there,
     * where SQL Server reads it).
     */
    private List<Check> checkLocalDirectory() {
        String command = "blueberry.secondarystorage.sqlserver.localDirectory";
        List<Check> checks = new ArrayList<>();
        Path directory;
        try {
            directory = Path.of(localDirectory.trim());
        } catch (java.nio.file.InvalidPathException e) {
            checks.add(new Check(false, "SQL Server local directory is not a valid path: [" + localDirectory + "]", command, e.getMessage()));
            return checks;
        }
        // Check 1: the folder can be read
        boolean readable = Files.isDirectory(directory) && Files.isReadable(directory);
        checks.add(readable
                ? new Check(true, "SQL Server local directory [" + directory + "] can be read (the backup file written in backupPath [" + backupPath + "] is moved from there into the container)", command, "")
                : new Check(false, "SQL Server local directory [" + directory + "] can't be read", command,
                "Blueberry must see the backupPath of the SQL Server [" + backupPath + "] in this directory (a shared volume), to move the backup file into the container."
                        + (Files.exists(directory) ? "" : " The directory does not exist.")));
        // Check 2: the folder can be written (a small file is written, then deleted)
        Check write;
        if (!readable) {
            write = new Check(false, "SQL Server local directory [" + directory + "] can't be written", command, "The directory can't be read.");
        } else {
            try {
                Path test = Files.createTempFile(directory, "blueberry-check-", ".tmp");
                Files.deleteIfExists(test);
                write = new Check(true, "SQL Server local directory [" + directory + "] can be written (needed by the restore: the file is copied back there, where SQL Server reads it)", command, "");
            } catch (IOException | RuntimeException e) {
                write = new Check(false, "SQL Server local directory [" + directory + "] can't be written", command,
                        "The restore copies the backup file from the container into this directory, where SQL Server reads it: " + e.getMessage());
            }
        }
        checks.add(write);
        return checks;
    }

    /**
     * The version of the SQL Server (JDBC), empty if the database does not answer. Asked at most once a minute
     */
    @Override
    public synchronized String getDatabaseVersion() {
        if (System.currentTimeMillis() - databaseVersionTime < VERSION_CACHE_MILLIS) {
            return databaseVersion;
        }
        String version = "";
        if (url != null && !url.isBlank()) {
            try {
                DriverManager.setLoginTimeout(3);
                try (Connection connection = connect()) {
                    version = connection.getMetaData().getDatabaseProductVersion();
                }
            } catch (SQLException e) {
                logger.debug("Can't read the version of SQL Server: {}", e.getMessage());
            }
        }
        databaseVersion = version == null ? "" : version;
        databaseVersionTime = System.currentTimeMillis();
        return databaseVersion;
    }

    @Override
    public PingStatus ping() {
        if (url == null || url.isBlank()) {
            return PingStatus.NOT_CONNECTED;
        }
        try {
            DriverManager.setLoginTimeout(3);
            try (Connection connection = connect()) {
                return connection.isValid(3) ? PingStatus.CONNECTED : PingStatus.NOT_CONNECTED;
            }
        } catch (SQLException e) {
            logger.debug("SQL Server ping failed: {}", e.getMessage());
            return PingStatus.NOT_CONNECTED;
        }
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(url, username, password);
    }
}



