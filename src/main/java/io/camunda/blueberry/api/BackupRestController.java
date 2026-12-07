package io.camunda.blueberry.api;

import io.camunda.blueberry.platform.componentconfig.OrchestrationParameter;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.camunda.blueberry.connect.BackupInfo;
import io.camunda.blueberry.platform.ExplorationCluster;
import io.camunda.blueberry.platform.rule.Rule;
import io.camunda.blueberry.connect.OptimizeConnect;
import io.camunda.blueberry.connect.ZeebeConnect;
import io.camunda.blueberry.exception.OperationException;
import io.camunda.blueberry.operation.OperationLog;
import io.camunda.blueberry.operation.backup.BackupCompleteness;
import io.camunda.blueberry.operation.backup.BackupJob;
import io.camunda.blueberry.operation.backup.BackupManager;
import io.camunda.blueberry.platform.componentconfig.OptimizeParameter;
import io.camunda.blueberry.platform.componentconfig.Parameter;
import io.camunda.blueberry.platform.componentconfig.ParameterDefinition;
import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("blueberry")


public class BackupRestController {

    private final ZeebeConnect zeebeConnect;
    private final BackupManager backupManager;
    private final OrchestrationParameter orchestrationParameter;
    Logger logger = LoggerFactory.getLogger(BackupRestController.class);
    // Not in the constructor: without Optimize, the lines of Optimize say it is disabled
    @Autowired(required = false)
    private OptimizeConnect optimizeConnect;
    @Autowired(required = false)
    private io.camunda.blueberry.backupname.BackupTagFactory backupTagFactory;
    // The status of the configuration (the rules). Not in the constructor, as the tests build the controller by hand
    @Autowired(required = false)
    private ExplorationCluster explorationCluster;

    public BackupRestController(ZeebeConnect zeebeConnect, BackupManager backupManager,
                                OrchestrationParameter orchestrationParameter) {
        this.zeebeConnect = zeebeConnect;
        this.backupManager = backupManager;
        this.orchestrationParameter = orchestrationParameter;
    }

    private static Map<String, Object> toBackupMap(BackupInfo obj, Long timezoneOffset, BackupJob backupJob) {
        Map<String, Object> mapRecord = new HashMap<>();
        mapRecord.put("backupId", obj.backupId);
        mapRecord.put("backupName", obj.backupName);
        mapRecord.put("components", obj.components.stream()
                .map(Object::toString)
                .collect(Collectors.toList()));
        mapRecord.put("backupTimeUTC", obj.backupTime);
        mapRecord.put("backupTimeOffset", obj.backupTime.minusMinutes(timezoneOffset));
        mapRecord.put("backupTime", DateOperation.dateTimeToHumanString(obj.backupTime, timezoneOffset));

        mapRecord.put("backupStatus", obj.status == null ? "" : obj.status.toString());
        if (backupJob != null && obj.backupId == backupJob.getBackupId()
                && BackupJob.JOBSTATUS.INPROGRESS.equals(backupJob.getJobStatus())) {
            mapRecord.put("backupStatus", BackupJob.JOBSTATUS.INPROGRESS.toString());
        }
        return mapRecord;
    }

    private static void applyCompleteness(Map<String, Object> mapRecord, BackupCompleteness.Detail detail) {
        mapRecord.put("complete", detail.complete());
        mapRecord.put("presentComponents", detail.presentComponents());
        mapRecord.put("missingComponents", detail.missingComponents());
    }

    /**
     * The backup configuration of the cluster: the variables CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_CONTINUOUS, _SCHEDULE and
     * _RETENTION_WINDOW (the actuator of Zeebe, else blueberry.orchestrationConfig).
     * <ul>
     *     <li>mode: CONTINUOUS or MANUAL, empty if the cluster does not say</li>
     *     <li>schedule, retentionWindow: the values, empty if unknown</li>
     *     <li>origin of each: ACTUATOR or CONFIG, empty if unknown</li>
     * </ul>
     */
    @GetMapping(value = "/api/backup/parameter", produces = "application/json")
    public Map<String, Object> backupParameter() {
        // the cluster is read now
        orchestrationParameter.refresh();
        return currentBackupParameter();
    }

    /**
     * The parameters as they are known now (no reload). The reload is POST /api/dashboard/parameter/refresh (DashboardRestController).
     */
    public Map<String, Object> currentBackupParameter() {
        Map<String, Parameter> parameters = orchestrationParameter.getParameters().stream()
                .collect(Collectors.toMap(Parameter::getName, p -> p));
        OrchestrationParameter.BackupMode mode = orchestrationParameter.getBackupContinuous();

        // Each parameter: its label (name), its value, where it comes from (origine: ACTUATOR or CONFIG), the variable (parameter)
        // and the command to find it (command)
        Map<String, Object> result = new LinkedHashMap<>();
        // The status of the configuration: the result of the rules (CORRECT, FAILED, INPROGRESS, DEACTIVATED), empty if no rule was checked
        Rule.RuleStatus ruleStatus = explorationCluster == null ? null : explorationCluster.rulesOk();
        result.put("status", entry("Status", ruleStatus == null ? "" : ruleStatus.toString(), null));
        result.put("backupmode", entry("Backup mode", mode, parameters.get(OrchestrationParameter.BACKUP_CONTINUOUS.name())));
        // The scheduler and the retention period belong to the continuous mode: they are blank in manual mode
        boolean manual = OrchestrationParameter.BackupMode.MANUAL.equals(mode);
        result.put("scheduler", manual ? entry("Scheduler", "", null)
                : entry("Scheduler", orchestrationParameter.getParameterString(OrchestrationParameter.BACKUP_SCHEDULE),
                parameters.get(OrchestrationParameter.BACKUP_SCHEDULE.name())));
        result.put("retention", manual ? entry("Orchestration Backup retention period", "", null)
                : entry("Orchestration Backup retention period", orchestrationParameter.getParameterString(OrchestrationParameter.BACKUP_RETENTION_WINDOW),
                parameters.get(OrchestrationParameter.BACKUP_RETENTION_WINDOW.name())));
        // The secondary storage (rdbms, elasticsearch...) and, for rdbms, the vendor of the database (postgres, sqlserver...), read in the JDBC url of the cluster
        result.put("secondarystorage", entry("Secondary storage", orchestrationParameter.getSecondaryStorage(),
                parameters.get(OrchestrationParameter.SECONDARY_STORAGE.name())));
        String databaseVendor = orchestrationParameter.getSecondaryStorageKind();
        result.put("databasevendor", entry("Database vendor", databaseVendor,
                databaseVendor.isEmpty() ? null : parameters.get(OrchestrationParameter.SECONDARY_STORAGE_RDBMS_URL.name())));

        // The prefixes of the indices of Elasticsearch / OpenSearch. The same Elasticsearch can hold the indices of the secondary storage, of
        // the Zeebe records and of Optimize, each with its own prefix
        String secondaryType = orchestrationParameter.getSecondaryStorage();
        boolean secondaryIsElastic = "elasticsearch".equalsIgnoreCase(secondaryType) || "opensearch".equalsIgnoreCase(secondaryType);
        // only when the secondary storage is Elasticsearch / OpenSearch
        result.put("secondaryprefix", secondaryIsElastic
                ? prefixEntry("Secondary storage prefix", orchestrationParameter.getSecondaryIndexPrefix(),
                parameters.get(OrchestrationParameter.SECONDARY_INDEX_PREFIX.name()),
                OrchestrationParameter.SECONDARY_INDEX_PREFIX, OrchestrationParameter.CONFIG_PREFIX)
                : entry("Secondary storage prefix", "", null));
        // Optimize: enabled or disabled, as the cluster says (its actuator), else the configuration
        boolean optimizeActive = optimizeConnect != null && optimizeConnect.isActive();
        Map<String, Object> optimize = new LinkedHashMap<>();
        optimize.put("name", "Optimize");
        optimize.put("value", optimizeActive ? "enabled" : "disabled");
        optimize.put("origine", optimizeConnect == null ? "" : optimizeConnect.getPresenceOrigin().toUpperCase(Locale.ROOT));
        optimize.put("parameter", optimizeConnect == null ? "" : "blueberry.optimizeActuatorUrl / blueberry.optimize.enabled");
        optimize.put("command", optimizeConnect == null ? "" : optimizeConnect.getPresenceCommand());
        result.put("optimize", optimize);
        // only when Optimize is valid: the Zeebe records are exported for it, and it has its own indices
        result.put("zeeberecordprefix", optimizeActive
                ? prefixEntry("Zeebe record prefix", orchestrationParameter.getZeebeRecordIndexPrefix(),
                parameters.get(OrchestrationParameter.ZEEBE_RECORD_INDEX_PREFIX.name()),
                OrchestrationParameter.ZEEBE_RECORD_INDEX_PREFIX, OrchestrationParameter.CONFIG_PREFIX)
                : entry("Zeebe record prefix", "", null));
        if (optimizeActive) {
            Parameter optimizePrefix = optimizeConnect.getIndexPrefixParameter();
            result.put("optimizeprefix", prefixEntry("Optimize prefix", optimizeConnect.getIndexPrefix(), optimizePrefix,
                    OptimizeParameter.OPTIMIZE_INDEX_PREFIX, OptimizeParameter.CONFIG_PREFIX));
        } else {
            result.put("optimizeprefix", entry("Optimize prefix", "", null));
        }
        return result;
    }

    /**
     * A prefix of indices: when no source gives it, the line shows the default of the configuration (CONFIG)
     */
    private Map<String, Object> prefixEntry(String name, String value, Parameter parameter, ParameterDefinition definition, String configPrefix) {
        if (parameter != null && parameter.getValue() != null) {
            return entry(name, value, parameter);
        }
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("name", name);
        entry.put("value", value);
        entry.put("origine", Parameter.Origin.CONFIG.name());
        entry.put("parameter", configPrefix + definition.blueberryConfig());
        entry.put("command", "config:" + configPrefix + definition.blueberryConfig());
        return entry;
    }

    /**
     * One parameter of the configuration
     *
     * @param name      the label
     * @param value     the value shown
     * @param parameter where the value was read, null if there is none
     */
    private Map<String, Object> entry(String name, Object value, Parameter parameter) {
        Map<String, Object> entry = new LinkedHashMap<>();
        boolean known = parameter != null && parameter.getValue() != null;
        String command = known ? parameter.getOriginCommand() : "";
        entry.put("name", name);
        entry.put("value", value);
        entry.put("origine", known ? parameter.getOrigin().name() : "");
        // the variable of the cluster (CAMUNDA_DATA_PRIMARYSTORAGE_BACKUP_CONTINUOUS) or the key of the configuration
        entry.put("parameter", command.contains(":") ? command.substring(command.indexOf(':') + 1) : command);
        entry.put("command", command);
        return entry;
    }

    /**
     * The steps of the backup, in the order of the job: the list of BackupJob.STEPS. The Backup page displays it.
     */
    @GetMapping(value = "/api/backup/steps", produces = "application/json")
    public Map<String, Object> steps() {
        List<Map<String, Object>> stepMaps = new java.util.ArrayList<>();
        for (int i = 0; i < BackupJob.STEPS.size(); i++) {
            stepMaps.add(Map.of("number", i + 1, "name", BackupJob.STEPS.get(i)));
        }
        Map<String, Object> result = new HashMap<>();
        result.put("steps", stepMaps);
        result.put("docsBackupUrl", BackupJob.BACKUP_DOC);
        return result;
    }

    @PostMapping(value = "/api/backup/start", produces = "application/json")
    public Map<String, Object> startBackup(@RequestBody BackupManager.BackupParameter backupParameter) {
        // Return the backupId if no one was given

        logger.info("Rest [/api/backup/start] policy[{}] nextId[{}] backupId[{}]", backupParameter.backupPolicy, backupParameter.nextId, backupParameter.backupId);
        try {
            backupManager.startBackup(backupParameter);
        } catch (OperationException e) {
            return e.getRecord();
        }
        // The backup is started asynchronously
        BackupJob backupJob = backupManager.getBackupJob();
        Map<String, Object> status = new HashMap<>();
        status.put("statusOperation", backupJob == null ? "STARTED" : backupJob.getJobStatus().toString());
        status.put("backupId", backupJob == null ? -1 : backupJob.getBackupId());

        return status;
    }

    private String tagOf(long backupId) {
        return backupTagFactory == null ? "" : backupTagFactory.getTag(backupId);
    }

    @GetMapping(value = "/api/backup/monitor", produces = "application/json")
    public MonitorStatus monitorBackup(@RequestParam(name = "timezoneoffset") Long timezoneOffset) {

        MonitorStatus monitorStatus = new MonitorStatus();
        monitorStatus.statusBackup = "READY";
        BackupJob backupJob = backupManager.getBackupJob();

        if (backupJob != null) {
            monitorStatus.statusBackup = backupJob.getJobStatus().toString();
            OperationLog operationLog = backupJob.getOperationLog();
            if (operationLog != null) {
                monitorStatus.step = operationLog.getCurrentStep();
                monitorStatus.totalSteps = operationLog.getTotalNumberOfSteps();
                monitorStatus.operationName = operationLog.getOperationName();
                monitorStatus.stepName = operationLog.getStepName();

                // get the last message
                monitorStatus.messages = operationLog.getMessages();

            }
            monitorStatus.backupId = backupJob.getBackupId();
        }
        monitorStatus.dateStatus = DateOperation.dateTimeToHumanString(DateOperation.getLocalDateTimeNow(), timezoneOffset);
        return monitorStatus;
    }

    /**
     * Return the list of existing Backup
     *
     * @return list of backup
     */
    @GetMapping(value = "/api/backup/list", produces = "application/json")
    public Map<String, Object> listBackups(@RequestParam(name = "timezoneoffset") Long timezoneOffset) {

        Map<String, Object> result = new HashMap<>();
        try {
            logger.debug("Rest [/api/backup/list]");

            BackupManager.ListBackupResult listBackupResult = backupManager.getListBackups();
            List<BackupCompleteness.Detail> completenessDetails = backupManager.getBackupCompletenessDetails();
            Map<Long, BackupCompleteness.Detail> completenessById = completenessDetails.stream()
                    .collect(Collectors.toMap(d -> d.backupId(), d -> d, (a, b) -> a));

            logger.info("Rest [/api/backup/list] found {} backups", listBackupResult.listBackups.size());
            BackupJob backupJob = backupManager.getBackupJob();

            List<Map<String, Object>> listBackupMap = listBackupResult.listBackups.stream().map(obj -> {
                        Map<String, Object> mapRecord = toBackupMap(obj, timezoneOffset, backupJob);
                        mapRecord.put("tag", tagOf(obj.backupId));
                        BackupCompleteness.Detail detail = completenessById.get(obj.backupId);
                        if (detail != null) {
                            applyCompleteness(mapRecord, detail);
                        }
                        return mapRecord;
                    })
                    .collect(Collectors.toCollection(ArrayList::new));

            if (backupJob != null) {
                // Attention, the backup is maybe complete, and already in the previous list
                Optional<BackupInfo> first = listBackupResult.listBackups.stream().filter(obj -> obj.backupId == backupJob.getBackupId()).findFirst();
                if (!first.isPresent()) {
                    listBackupMap.add(0, Map.of("backupId", backupJob.getBackupId(),
                            "tag", tagOf(backupJob.getBackupId()),
                            "backupName", "",
                            "backupTime", DateOperation.dateTimeToHumanString(DateOperation.getLocalDateTimeNow(), timezoneOffset),
                            "backupStatus", backupJob.getJobStatus().toString()));
                }
            }
            result.put("listBackups", listBackupMap);

            result.put("listUrlsBackup", listBackupResult.listUrls.entrySet().stream()
                    .map(entry -> {
                        Map<String, Object> map = new HashMap<>();
                        map.put("name", entry.getKey());
                        map.put("url", entry.getValue());
                        return map;
                    })
                    .collect(Collectors.toList()));


            result.put("errorMessage", listBackupResult.listErrors.stream()
                    .map(OperationException::getMessage)
                    .distinct()
                    .collect(Collectors.joining(";")));
            result.put("error", listBackupResult.listErrors.stream()
                    .map(OperationException::getError)
                    .collect(Collectors.joining(";")));

            return result;
        } catch (OperationException oe) {
            result.put("errorMessage", oe.getMessage());
            result.put("error", oe.getError());
            return result;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @GetMapping(value = "/api/backup/completeness", produces = "application/json")
    public Map<String, Object> backupCompleteness(@RequestParam(name = "timezoneoffset", required = false) Long timezoneOffset) {
        Map<String, Object> result = new HashMap<>();
        try {
            List<BackupCompleteness.Detail> details = backupManager.getBackupCompletenessDetails();
            List<Map<String, Object>> rows = details.stream().map(d -> {
                Map<String, Object> row = new HashMap<>();
                row.put("backupId", d.backupId());
                row.put("complete", d.complete());
                row.put("presentComponents", d.presentComponents());
                row.put("missingComponents", d.missingComponents());
                row.put("backupStatus", d.backupStatus());
                return row;
            }).collect(Collectors.toList());
            result.put("backups", rows);
            return result;
        } catch (OperationException oe) {
            result.put("errorMessage", oe.getMessage());
            result.put("error", oe.getError());
            return result;
        }
    }

    private class MonitorStatus {
        @JsonProperty
        String statusBackup;
        @JsonProperty
        int step;
        @JsonProperty
        int totalSteps;
        @JsonProperty
        String operationName;
        @JsonProperty
        String stepName;

        @JsonProperty
        String dateStatus;
        @JsonProperty
        Long backupId;
        @JsonProperty
        List<OperationLog.Message> messages;
    }
}



