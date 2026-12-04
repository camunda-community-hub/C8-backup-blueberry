package io.camunda.blueberry.backupname;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.camunda.blueberry.connect.ZeebeConnect;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Zeebe has no name or tag for a backup. Blueberry keeps them in a cluster variable of the cluster, named "blueberry" (a JSON value): it is
 * saved with the backups, it has no retention, and no other storage is needed.
 * <pre>
 * { "202612031200": { "tag": "before-migration" } }
 * </pre>
 * Every access to the REST API goes through {@link ZeebeConnect}. All the tags are read at the start, then kept in memory; a write saves the
 * whole variable. A backup without tag is just not in the map.
 */
@Component
public class BackupTagFactory {

    public static final String CLUSTER_VARIABLE_NAME = "blueberry";

    private static final Logger logger = LoggerFactory.getLogger(BackupTagFactory.class);

    private final ZeebeConnect zeebeConnect;
    private final ObjectMapper objectMapper;

    private final Map<Long, BackupTag> tags = new HashMap<>();
    // false while the cluster variable was never read (the cluster was not reachable): it is read again at the next access
    private boolean loaded = false;

    public BackupTagFactory(ZeebeConnect zeebeConnect, ObjectMapper objectMapper) {
        this.zeebeConnect = zeebeConnect;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void load() {
        reload();
    }

    /**
     * Read the cluster variable again. A cluster which does not answer, or without the variable, gives an empty map.
     */
    public synchronized void reload() {
        try {
            JsonNode value = zeebeConnect.readClusterVariable(CLUSTER_VARIABLE_NAME);
            tags.clear();
            // null: the variable does not exist yet. The cluster answered: nothing to read again
            if (value != null && value.isObject()) {
                Iterator<Map.Entry<String, JsonNode>> fields = value.fields();
                while (fields.hasNext()) {
                    Map.Entry<String, JsonNode> field = fields.next();
                    try {
                        tags.put(Long.parseLong(field.getKey()), new BackupTag(field.getValue().path("tag").asText("")));
                    } catch (NumberFormatException e) {
                        logger.warn("Cluster variable [{}]: [{}] is not a backup id, ignored", CLUSTER_VARIABLE_NAME, field.getKey());
                    }
                }
            }
            loaded = true;
            logger.info("Cluster variable [{}]: {} backup tags read", CLUSTER_VARIABLE_NAME, tags.size());
        } catch (Exception e) {
            loaded = false;
            logger.warn("Cluster variable [{}] can't be read (the cluster does not answer?): {}", CLUSTER_VARIABLE_NAME, e.getMessage());
        }
    }

    /**
     * @return all the tags, by backup id
     */
    public synchronized Map<Long, BackupTag> getTags() {
        if (!loaded) {
            reload();
        }
        return Collections.unmodifiableMap(new HashMap<>(tags));
    }

    /**
     * @return the tag of the backup, empty if there is none
     */
    public synchronized String getTag(long backupId) {
        BackupTag backupTag = getTags().get(backupId);
        return backupTag == null ? "" : backupTag.getTag();
    }

    /**
     * Give a tag to a backup, and save the cluster variable. An empty tag removes it.
     *
     * @return true if the variable is saved
     */
    public synchronized boolean setTag(long backupId, String tag) {
        if (!loaded) {
            reload();
        }
        String clean = tag == null ? "" : tag.trim();
        BackupTag previous = tags.get(backupId);
        if (clean.isEmpty()) {
            tags.remove(backupId);
        } else {
            tags.put(backupId, new BackupTag(clean));
        }
        try {
            ObjectNode value = objectMapper.createObjectNode();
            for (Map.Entry<Long, BackupTag> entry : tags.entrySet()) {
                value.putObject(String.valueOf(entry.getKey())).put("tag", entry.getValue().getTag());
            }
            zeebeConnect.saveClusterVariable(CLUSTER_VARIABLE_NAME, value);
            return true;
        } catch (Exception e) {
            // the memory must say what is saved
            if (previous == null) {
                tags.remove(backupId);
            } else {
                tags.put(backupId, previous);
            }
            logger.error("Cluster variable [{}] can't be saved: {}", CLUSTER_VARIABLE_NAME, e.getMessage());
            return false;
        }
    }
}
