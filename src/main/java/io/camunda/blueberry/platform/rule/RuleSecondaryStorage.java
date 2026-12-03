package io.camunda.blueberry.platform.rule;

import io.camunda.blueberry.platform.componentconfig.OrchestrationParameter;
import io.camunda.blueberry.config.BlueberryConfig;
import io.camunda.blueberry.connect.OperationResult;
import io.camunda.blueberry.connect.secondary.ElasticSearchConnect;
import io.camunda.blueberry.connect.secondary.SecondaryStorageFactory;
import io.camunda.blueberry.connect.secondary.SecondaryStorageInt;
import io.camunda.blueberry.platform.componentconfig.Parameter;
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
        return "The data of Operate and Tasklist (and the Zeebe records) are in the secondary storage: Elasticsearch, OpenSearch or a database. "
                + "Blueberry reads it in the configuration of the cluster (camunda.data.secondary-storage.type, via the actuator 'env' of Zeebe). "
                + "If the cluster does not give it, Blueberry uses the value blueberry.orchestrationConfig.secondaryStorage.type of its configuration. "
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
            ruleInfo.addError("The secondary storage is unknown: the cluster does not give it, and blueberry.orchestrationConfig.secondaryStorage.type is not set. "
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
            ruleInfo.addInfo(3, "Check UserName", "", "Username (CAMUNDA_DATA_SECONDARYSTORAGE_RDBMS_USERNAME) must be defined, no way to check it (orchestration mask them)");
            ruleInfo.addInfo(4, "Check Password", "", "Username (CAMUNDA_DATA_SECONDARYSTORAGE_RDBMS_PASSWORD) must be defined, no way to check it (orchestration mask them)");

        }

        // Does the backup is executable by Blueberry?
        Boolean backupSecondaryStorage = blueberryConfig.getBackupSecondaryStorage();
        if (Boolean.FALSE.equals(backupSecondaryStorage)) {
            // it is acceptable only in the mode is Continous
            OrchestrationParameter.BackupMode backupMode = orchestrationParameter.getBackupContinuous();
            ruleInfo.addVerifications(5, "Backup of SecondaryStorage is not managed by Blueberry: backupMode must be CONTINUOUS (" + backupMode.name() + ") - parameter CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_CONTINUOUS",
                    backupMode.equals(OrchestrationParameter.BackupMode.CONTINUOUS) ? RuleStatus.CORRECT : RuleStatus.CORRECT, "");
        } else {
            ruleInfo.addInfo(6, "Blueberry is asked to manage the secondary storage",
                    "config:"+BlueberryConfig.CONFIG_BACKUPSECONDARYSTORAGE,
                    "Via this variable, Blueberry will execute the backup on the secondary storage (Elasticsearch, OpenSearch, a database). The backup is different for each type of secondary storage.");

            // Does Blueberry know how to back it up?
            SecondaryStorageInt secondaryStorage = secondaryStorageFactory.getSecondaryStorage();
            ruleInfo.addVerifications(7, "Secondary storage not supported by Blueberry ["
                            + orchestrationParameter.getSecondaryStorage()
                            + "] Jdbc(" + orchestrationParameter.getSecondaryStorageRdbmsUrl() + ")",
                    secondaryStorage == null ? RuleStatus.FAILED : RuleStatus.CORRECT,
                    orchestrationParameter.getParameter(OrchestrationParameter.SECONDARY_STORAGE).getOriginCommand());
            if (secondaryStorage==null) {
                ruleInfo.addError("Blueberry does not know how to back up the secondary storage");
                ruleInfo.setStatus(RuleStatus.FAILED);
            } else  {

                // How to reach the database: one verification per piece of information (the cluster says it, else the configuration)
                for (SecondaryStorageInt.Check information : secondaryStorage.checkConnectionInformation()) {
                    if (information.success()) {
                        ruleInfo.addVerifications(8, "Information: "+ information.action(), RuleStatus.CORRECT, information.command());
                    } else {
                        ruleInfo.addVerificationsWithError(8, "Information: "+information.action(), RuleStatus.FAILED, information.command(), information.detail());
                        ruleInfo.addError(information.action());
                        ruleInfo.setStatus(RuleStatus.FAILED);
                    }
                }

                // The tools the storage needs (PostgreSQL: pg_dump and pg_restore): one verification per tool, with the version found
                for (SecondaryStorageInt.Check tool : secondaryStorage.checkTools()) {
                    if (tool.success()) {
                        ruleInfo.addVerifications(9, tool.action(), RuleStatus.CORRECT, tool.command());
                    } else {
                        ruleInfo.addVerificationsWithError(9, "Tool: "+ tool.action(), RuleStatus.FAILED, tool.command(), tool.detail());
                        ruleInfo.addError(tool.action());
                        ruleInfo.setStatus(RuleStatus.FAILED);
                    }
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
                    + "(403 No backup repository configured). Set CAMUNDA_DATA_SECONDARYSTORAGE_ELASTICSEARCH_BACKUP_REPOSITORYNAME (camunda.data.secondary-storage.elasticsearch.backup.repository-name) on the cluster"
                    + "or blueberry.orchestrationConfig.secondaryStorage.elasticsearch.backup.repositoryName in Blueberry");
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



