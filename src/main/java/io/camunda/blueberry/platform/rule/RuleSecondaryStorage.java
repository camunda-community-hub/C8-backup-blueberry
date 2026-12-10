package io.camunda.blueberry.platform.rule;

import io.camunda.blueberry.config.BlueberryConfig;
import io.camunda.blueberry.connect.OperationResult;
import io.camunda.blueberry.connect.container.Container;
import io.camunda.blueberry.connect.secondary.*;
import io.camunda.blueberry.platform.componentconfig.OrchestrationParameter;
import io.camunda.blueberry.platform.componentconfig.Parameter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Get the secondary storage of the cluster (Elasticsearch, OpenSearch, a database), and check that Blueberry knows how to
 * back it up.
 * The value is the parameter secondaryStorage of the orchestration cluster: it is read in the actuator /actuator/env of Zeebe
 * (camunda.data.secondary-storage.type), else in blueberry.orchestrationConfig.secondaryStorage. Each verification gives the
 * value in [] and its origin in ().
 */
@Component
public class RuleSecondaryStorage implements Rule {
    private final SecondaryStorageFactory secondaryStorageFactory;
    private final OrchestrationParameter orchestrationParameter;
    private final ElasticSearchConnect elasticSearchConnect;
    private final BlueberryConfig blueberryConfig;
    // field injection: the constructor stays the one the tests use
    @Autowired(required = false)
    private SecondaryStorageContainer secondaryStorageContainer;

    RuleSecondaryStorage(SecondaryStorageFactory secondaryStorageFactory, OrchestrationParameter orchestrationParameter,
                         ElasticSearchConnect elasticSearchConnect, BlueberryConfig blueberryConfig) {
        this.secondaryStorageFactory = secondaryStorageFactory;
        this.orchestrationParameter = orchestrationParameter;
        this.elasticSearchConnect = elasticSearchConnect;
        this.blueberryConfig = blueberryConfig;
    }

    @Override
    public boolean validRule() {
        return true;
    }

    @Override
    public String getName() {
        return "Secondary storage";
    }

    @Override
    public String getExplanations() {
        return "The data of Operate and Tasklist live in the secondary storage: Elasticsearch, OpenSearch or a database. "
                + "Blueberry reads it in the configuration of the cluster (" + OrchestrationParameter.SECONDARY_STORAGE.propertyName() + ", via the actuator). "
                + "If the cluster does not give it, Blueberry uses the value " + OrchestrationParameter.configKey(OrchestrationParameter.SECONDARY_STORAGE) + ". "
                + "The backup of the secondary storage is different for each type.";
    }

    @Override
    public List<String> getUrlDocumentation() {
        return List.of("https://docs.camunda.io/docs/self-managed/operational-guides/backup-restore/backup-and-restore/");
    }

    @Override
    public RuleInfo check() {
        return operation(false);
    }

    private RuleInfo operation(boolean execute) {
        RuleInfo ruleInfo = new RuleInfo(this);
        Parameter parameterTypeSecondaryStorage = secondaryStorageFactory.getValue();
        String valueTypeSecondaryStorage = parameterTypeSecondaryStorage.getValue() == null ? "" : parameterTypeSecondaryStorage.getValue().toString();

        // parameterTypeSecondaryStorage : rdbms, elasticsearch, opensearch
        if (valueTypeSecondaryStorage.isEmpty()) {
            ruleInfo.addVerifications(1, "Secondary storage of the cluster: " + parameterTypeSecondaryStorage.getHumanInformation(), RuleStatus.FAILED,
                    orchestrationParameter.getParameter(OrchestrationParameter.SECONDARY_STORAGE).getOriginCommand());
            ruleInfo.addError("The secondary storage is unknown: the cluster does not give it, and " + OrchestrationParameter.configKey(OrchestrationParameter.SECONDARY_STORAGE) + " is not set. "
                    + "Set it to one of: " + String.join(", ", secondaryStorageFactory.getSupportedNames()));
            ruleInfo.setStatus(RuleStatus.FAILED);
            return ruleInfo;
        }
        ruleInfo.addVerifications(1, "Secondary storage known: " + parameterTypeSecondaryStorage.getHumanInformation(), RuleStatus.CORRECT,
                orchestrationParameter.getParameter(OrchestrationParameter.SECONDARY_STORAGE).getOriginCommand());

        // "rdbms" is a type: the database is read in the JDBC url of the cluster
        if ("rdbms".equalsIgnoreCase(valueTypeSecondaryStorage)) {
            String url = orchestrationParameter.getParameterString(OrchestrationParameter.SECONDARY_STORAGE_RDBMS_URL);
            // The version is asked to the database (blueberry.secondarystorage.postgres.*, blueberry.secondarystorage.sqlserver.*): it can differ in the way to reach it from the JDBC url
            String kindDatabase = orchestrationParameter.getSecondaryStorageKind();
            SecondaryStorageInt database = secondaryStorageFactory.getSecondaryStorage();
            String version = database == null ? "" : database.getDatabaseVersion();
            ruleInfo.addVerifications(2, "Database of the secondary storage [" + (kindDatabase.isEmpty() ? "unknown" : kindDatabase) + "] from the JDBC url " + orchestrationParameter.getParameter(OrchestrationParameter.SECONDARY_STORAGE_RDBMS_URL).getHumanInformation()
                            + ", version "
                            + (version.isBlank() ? "unknown (the database does not answer to Blueberry)" : "[" + version + "]"),
                    kindDatabase.isEmpty() ? RuleStatus.FAILED : RuleStatus.CORRECT,
                    orchestrationParameter.getParameter(OrchestrationParameter.SECONDARY_STORAGE_RDBMS_URL).getOriginCommand());

            // no need to check username and password: orchestration mask them
            ruleInfo.addInfo(3, "Check UserName", "", "Username (" + PostgresConnect.RDBMS_USERNAME_VARIABLE + ") must be defined, no way to check it (orchestration mask them)");
            ruleInfo.addInfo(4, "Check Password", "", "Password (" + PostgresConnect.RDBMS_PASSWORD_VARIABLE + ") must be defined, no way to check it (orchestration mask them)");

        }

        // Does the backup is executable by Blueberry?
        Boolean backupSecondaryStorage = blueberryConfig.getBackupSecondaryStorage();
        if (Boolean.FALSE.equals(backupSecondaryStorage)) {
            // it is acceptable only in the mode is Continous
            OrchestrationParameter.BackupMode backupMode = orchestrationParameter.getBackupContinuous();
            ruleInfo.addVerifications(5, "Backup of SecondaryStorage is not managed by Blueberry: backupMode must be CONTINUOUS (" + backupMode.name() + ") - parameter " + OrchestrationParameter.BACKUP_CONTINUOUS.envName(),
                    RuleStatus.CORRECT, "");
        } else {
            ruleInfo.addInfo(6, "Blueberry is asked to manage the secondary storage",
                    "config:" + BlueberryConfig.CONFIG_BACKUPSECONDARYSTORAGE,
                    "Via this variable, Blueberry will execute the backup on the secondary storage (Elasticsearch, OpenSearch, a database). The backup is different for each type of secondary storage.");

            // Does Blueberry know how to back it up?
            SecondaryStorageInt secondaryStorage = secondaryStorageFactory.getSecondaryStorage();
            ruleInfo.addVerifications(7, "Secondary storage not supported by Blueberry ["
                            + orchestrationParameter.getSecondaryStorage()
                            + "] Jdbc(" + orchestrationParameter.getSecondaryStorageRdbmsUrl() + ")",
                    secondaryStorage == null ? RuleStatus.FAILED : RuleStatus.CORRECT,
                    orchestrationParameter.getParameter(OrchestrationParameter.SECONDARY_STORAGE).getOriginCommand());
            if (secondaryStorage == null) {
                ruleInfo.addError("Blueberry does not know how to back up the secondary storage");
                ruleInfo.setStatus(RuleStatus.FAILED);
            } else {

                // Is the backup file moved into the container? An information first: the checks which follow depend on it
                Boolean moveSetting = secondaryStorage.getMoveInContainerSetting();

                String moveKey = "blueberry.secondarystorage." + secondaryStorage.getName().toLowerCase(java.util.Locale.ROOT) + ".moveInContainer";
                ruleInfo.addInfo(8, "Move the backup file in the container: " + moveKey + " = " + moveSetting, moveKey,
                        Boolean.TRUE.equals(moveSetting)
                                ? "After the backup, Blueberry copies the file into the container: it must read and write the folder where the file is written."
                                : "The backup file stays where it is written: Blueberry does not copy it into the container, so it does not need to access the backup path.");


                // How to reach the database: one verification per piece of information (the cluster says it, else the configuration)
                for (SecondaryStorageInt.Check check : secondaryStorage.checkEnvironment()) {
                    boolean success = check.success();
                    String action = check.action();
                    String command = check.command();
                    String detail = check.detail();
                    if (success) {
                        ruleInfo.addVerifications(9, action, RuleStatus.CORRECT, command);
                    } else {
                        ruleInfo.addVerificationsWithError(9, action, RuleStatus.FAILED, command, detail);
                        ruleInfo.addError(action);
                        ruleInfo.setStatus(RuleStatus.FAILED);
                    }
                }

                // The tools the storage needs (PostgreSQL: pg_dump and pg_restore): one verification per tool, with the version found
                for (SecondaryStorageInt.Check check : secondaryStorage.checkTools()) {
                    boolean success = check.success();
                    String action = check.action();
                    String command = check.command();
                    String detail = check.detail();
                    if (success) {
                        ruleInfo.addVerifications(10, action, RuleStatus.CORRECT, command);
                    } else {
                        ruleInfo.addVerificationsWithError(10, "Tool: " + action, RuleStatus.FAILED, command, detail);
                        ruleInfo.addError(action);
                        ruleInfo.setStatus(RuleStatus.FAILED);
                    }
                }

                // The storage keeps the files of its backups in a folder of the container (the dump of a database)
                String storageFolder = secondaryStorage.getStorageDirectory();
                if (storageFolder != null && !storageFolder.isBlank()) {
                    checkStorageFolder(ruleInfo, storageFolder.trim(), execute);
                }

                // The history backup (POST /v2/backups/history) snapshots the indices of Elasticsearch or OpenSearch: the cluster must know
                // the snapshot repository, and the repository must exist. Whatever the result of the previous verifications.
                if ("elasticsearch".equalsIgnoreCase(valueTypeSecondaryStorage) || "opensearch".equalsIgnoreCase(valueTypeSecondaryStorage)) {
                    checkHistorySnapshot(ruleInfo, execute);
                }
            }


        }
        if (ruleInfo.inProgress()) {
            ruleInfo.setStatus(RuleStatus.CORRECT);
        }

        return ruleInfo;
    }

    /**
     * SecSto.10: the container contains the folder where the storage keeps its backup files. Configure creates it.
     * SecSto.11: Blueberry can write in this folder: a small file "checkWrite" is written, then deleted.
     */
    private void checkStorageFolder(RuleInfo ruleInfo, String folder, boolean execute) {
        String command = "blueberry.secondarystorage.*.storageDirectory";
        Container container = secondaryStorageContainer == null ? null : secondaryStorageContainer.find();
        String problem = container == null
                ? "The container [" + (secondaryStorageContainer == null ? "" : secondaryStorageContainer.getContainerType()) + "] of the cluster is unknown"
                : container.getConfigurationProblem();
        if (problem != null) {
            ruleInfo.addVerificationsWithError(10, "Container folder [" + folder + "]: the container can't be reached", RuleStatus.FAILED, command, problem);
            ruleInfo.addError("The files of the backup are kept in the container: " + problem);
            ruleInfo.setStatus(RuleStatus.FAILED);
            return;
        }
        String where = "folder [" + folder + "] of the container " + container.getInformation();

        // SecSto.10: the folder exists
        boolean exists;
        try {
            exists = container.folderExists(folder);
        } catch (java.io.IOException | RuntimeException e) {
            ruleInfo.addVerificationsWithError(10, "Does the container contain the " + where + "?", RuleStatus.FAILED, command, e.getMessage());
            ruleInfo.addError("Can't read the container: " + e.getMessage());
            ruleInfo.setStatus(RuleStatus.FAILED);
            return;
        }
        if (exists) {
            ruleInfo.addVerifications(10, "The container contains the " + where, RuleStatus.CORRECT, command);
        } else if (!execute) {
            ruleInfo.addVerifications(10, "The container does not contain the " + where, RuleStatus.FAILED, command);
            ruleInfo.addError("The folder [" + folder + "] does not exist in the container: use Configure to create it");
            ruleInfo.setStatus(RuleStatus.FAILED);
            return;
        } else {
            try {
                container.createFolder(folder);
                ruleInfo.addActivity(10, "The " + where + " is created", RuleStatus.DONEWITHSUCCESS, command);
            } catch (java.io.IOException | RuntimeException e) {
                ruleInfo.addVerificationsWithError(10, "Create the " + where, RuleStatus.FAILED, command, e.getMessage());
                ruleInfo.addError("Can't create the folder [" + folder + "] in the container: " + e.getMessage());
                ruleInfo.setStatus(RuleStatus.FAILED);
                return;
            }
        }

        // SecSto.11: Blueberry can write in the folder
        try {
            container.checkWrite(folder);
            ruleInfo.addVerifications(11, "Blueberry can write in the " + where + " (file " + Container.CHECK_WRITE_FILE + " written, then deleted)", RuleStatus.CORRECT, command);
        } catch (java.io.IOException | RuntimeException e) {
            ruleInfo.addVerificationsWithError(11, "Blueberry can't write in the " + where, RuleStatus.FAILED, command, e.getMessage());
            ruleInfo.addError("Blueberry can't write in the folder [" + folder + "] of the container: " + e.getMessage());
            ruleInfo.setStatus(RuleStatus.FAILED);
        }
    }

    /**
     * 1. the name of the snapshot repository is known (the cluster, else the configuration of Blueberry): CORRECT or FAILED
     * 2. the repository exists in Elasticsearch: CORRECT; else FAILED (check) or INPROGRESS (configure)
     * 3. configure: create the repository: CORRECT or FAILED
     */
    private void checkHistorySnapshot(RuleInfo ruleInfo, boolean execute) {
        Parameter parameter = orchestrationParameter.getParameter(OrchestrationParameter.BACKUP_REPOSITORY_NAME);
        String name = orchestrationParameter.getParameterString(OrchestrationParameter.BACKUP_REPOSITORY_NAME);
        String human = parameter == null ? "[" + name + "] source config" : parameter.getHumanInformation();

        // 1. The name must exist AND come from orchestration
        if (name.isEmpty() || parameter.getOrigin().equals(Parameter.Origin.CONFIG)) {
            ruleInfo.addVerifications(10, "Snapshot name: " + human + " : orchestration does not know that name and will failed.", RuleStatus.FAILED,
                    orchestrationParameter.getParameter(OrchestrationParameter.BACKUP_REPOSITORY_NAME).getOriginCommand());
            ruleInfo.addError("Orchestration does not know the name of the Elasticsearch snapshot: POST /v2/backups/history will be refused by the cluster "
                    + "(403 No backup repository configured). Set " + OrchestrationParameter.BACKUP_REPOSITORY_NAME.envName() + " (" + OrchestrationParameter.BACKUP_REPOSITORY_NAME.propertyName() + ") on the cluster"
                    + "or " + OrchestrationParameter.configKey(OrchestrationParameter.BACKUP_REPOSITORY_NAME) + " in Blueberry");
            ruleInfo.setStatus(RuleStatus.FAILED);
            return;
        }
        // The secondary storage declares several Elasticsearch nodes: the repository must exist on each of them (instead of the single check below)
        List<String> nodes = orchestrationParameter.getSecondaryStorageUrls();
        if (!nodes.isEmpty()) {
            ElasticsearchNodesCheck.check(ruleInfo, 14, 15, orchestrationParameter.getParameter(OrchestrationParameter.SECONDARY_STORAGE_URLS), nodes, name, elasticSearchConnect);
            return;
        }

        ruleInfo.addVerifications(11, "Check existence of the Snapshot repository: " + human, RuleStatus.CORRECT,
                orchestrationParameter.getParameter(OrchestrationParameter.BACKUP_REPOSITORY_NAME).getOriginCommand());

        // 2. The repository exists in Elasticsearch?
        OperationResult exist = elasticSearchConnect.existRepository(name);
        if (exist.resultBoolean) {
            ruleInfo.addVerifications(12, "Snapshot repository: " + human + " is created in Elasticsearch", RuleStatus.CORRECT, exist.command);
            return;
        }
        ruleInfo.addVerifications(12, "Snapshot repository: " + human + " is not created in Elasticsearch",
                execute ? RuleStatus.INPROGRESS : RuleStatus.FAILED, exist.command);
        if (!execute) {
            ruleInfo.addError("The snapshot repository:[" + name + "] does not exist in Elasticsearch: use Configure to create it");
            ruleInfo.setStatus(RuleStatus.FAILED);
            return;
        }

        // 3. Create it
        OperationResult created = elasticSearchConnect.createRepository(name,
                orchestrationParameter.getParameterString(OrchestrationParameter.CONTAINER_CONTAINERTYPE),
                blueberryConfig.getZeebeRecordContainerBasePath());
        if (created.success) {
            ruleInfo.addActivity(13, "Snapshot repository " + human + " is created in Elasticsearch", RuleStatus.DONEWITHSUCCESS, created.command);
        } else {
            ruleInfo.addVerifications(13, "Create the snapshot repository " + human + " in Elasticsearch", RuleStatus.FAILED, created.command);
            ruleInfo.addError("Error when creating the snapshot repository in Elasticsearch: " + created.details);
            ruleInfo.setStatus(RuleStatus.FAILED);
        }
    }

    @Override
    public RuleInfo configure() {
        // Creates the snapshot repository of the history backup when it is missing
        return operation(true);
    }
}



