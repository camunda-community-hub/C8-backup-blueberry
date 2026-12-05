package io.camunda.blueberry.api;

import io.camunda.blueberry.exception.OperationException;
import io.camunda.blueberry.operation.purge.PurgeManager;
import io.camunda.blueberry.operation.purge.PurgeOperation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("blueberry")

public class PurgeRestController {
    private final Logger logger = LoggerFactory.getLogger(PurgeRestController.class);

    private static final java.time.format.DateTimeFormatter DATE_FROM_FORMAT = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final PurgeManager purgeManager;

    public PurgeRestController(PurgeManager purgeManager) {
        this.purgeManager = purgeManager;
    }

    /**
     * The backups to delete
     */
    public static class DeleteRequest {
        public List<Long> backupIds;
    }

    /**
     * Delete the backups. DESTRUCTIVE.
     *
     * @return for each backup: {"<backupId>": {"status": "REMOVED" or "ERROR", "message": ""}}
     */
    @PostMapping(value = "/api/purge/delete", produces = "application/json")
    public Object delete(@RequestBody DeleteRequest request) {
        if (request == null || request.backupIds == null || request.backupIds.isEmpty()) {
            return Map.of("error", "no_backup", "errorMessage", "backupIds must contain at least one backup");
        }
        logger.info("Rest [/api/purge/delete] backupIds[{}]", request.backupIds);
        return purgeManager.purge(request.backupIds);
    }

    /**
     * Check the purge of the backups given: nothing is deleted.
     *
     * @return {"message": {"level": "ERROR" or "WARNING", "content": "..."}}, message is null when there is no problem
     */
    @PostMapping(value = "/api/purge/check", produces = "application/json")
    public Object check(@RequestBody DeleteRequest request) {
        if (request == null || request.backupIds == null) {
            return Map.of("error", "no_backup", "errorMessage", "backupIds is required");
        }
        try {
            logger.info("Rest [/api/purge/check] backupIds[{}]", request.backupIds);
            Map<String, Object> result = new java.util.LinkedHashMap<>();
            result.put("message", purgeManager.check(request.backupIds));
            return result;
        } catch (OperationException e) {
            return e.getRecord();
        }
    }

    /**
     * Estimate which backups will be purged. Nothing is deleted.
     *
     * @param backupId    the backup (optional)
     * @param backupDate  the backups up to this date, included (optional): an instant, for example 2026-12-02T23:30:00.000Z
     * @param backupDateFromSt the backups up to this date, included (optional): the same as backupDate, as a text "yyyy-MM-dd HH:mm", for example 2026-12-04 15:05. In the time zone of the caller (see timezoneoffset), UTC without it
     * @param timezoneOffset the offset of the caller in minutes, as JavaScript getTimezoneOffset() (optional, default 0)
     * @param keepPartialConsistent true (default): the scope is extended with the PARTIAL backups after its last backup, so no partial backup is left without its base
     * @param backupScope UNIQUE: the backupId only. BEFORE: all the backups up to the backupId, included
     * @return the number of backups, and the backups
     */
    @GetMapping(value = "/api/purge/scope", produces = "application/json")
    public Object scope(@RequestParam(name = "backupId", required = false) Long backupId,
                        @RequestParam(name = "backupDate", required = false) String backupDate,
                        @RequestParam(name = "backupDateFromSt", required = false) String backupDateFromSt,
                        @RequestParam(name = "timezoneoffset", required = false) Integer timezoneOffset,
                        @RequestParam(name = "keepPartialConsistent", required = false, defaultValue = "true") boolean keepPartialConsistent,
                        @RequestParam(name = "backupScope", required = false) String backupScope) {
        try {
            logger.info("Rest [/api/purge/scope] backupId[{}] backupDate[{}] backupDateFromSt[{}] backupScope[{}]", backupId, backupDate, backupDateFromSt, backupScope);
            LocalDateTime date = null;
            if (backupDate != null && !backupDate.isBlank()) {
                try {
                    date = LocalDateTime.ofInstant(Instant.parse(backupDate.trim()), ZoneOffset.UTC);
                } catch (Exception e) {
                    return Map.of("error", "invalid_backup_date", "errorMessage", "backupDate must be an instant like 2026-12-02T23:30:00.000Z: " + backupDate);
                }
            }
            LocalDateTime dateFrom = null;
            if (backupDateFromSt != null && !backupDateFromSt.isBlank()) {
                try {
                    dateFrom = LocalDateTime.parse(backupDateFromSt.trim(), DATE_FROM_FORMAT)
                            .plusMinutes(timezoneOffset == null ? 0 : timezoneOffset);
                } catch (Exception e) {
                    return Map.of("error", "invalid_backup_date_from", "errorMessage", "backupDateFromSt must be like 2026-12-04 15:05: " + backupDateFromSt);
                }
            }
            PurgeManager.BACKUPSCOPE scope = PurgeManager.BACKUPSCOPE.UNIQUE;
            if (backupScope != null && !backupScope.isBlank()) {
                try {
                    scope = PurgeManager.BACKUPSCOPE.valueOf(backupScope.trim().toUpperCase());
                } catch (IllegalArgumentException e) {
                    return Map.of("error", "invalid_backup_scope", "errorMessage", "backupScope must be UNIQUE or BEFORE: " + backupScope);
                }
            }
            PurgeOperation purgeOperation = purgeManager.getScope(backupId, date, dateFrom, scope, keepPartialConsistent);
            return purgeOperation;
        } catch (OperationException e) {
            return e.getRecord();
        }
    }
}
