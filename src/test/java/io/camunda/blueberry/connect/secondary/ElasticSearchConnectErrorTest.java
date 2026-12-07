package io.camunda.blueberry.connect.secondary;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ElasticSearchConnectErrorTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void hasTopLevelElasticsearchErrorIgnoresNestedErrorFieldInTemplateResponse() {
        String kibanaLike = """
                {"index_templates":[{"name":".kibana-reporting","index_template":{"template":{"mappings":{"properties":{"error":{"type":"keyword"}}}}}}]}
                """;
        assertFalse(ElasticSearchConnect.hasTopLevelElasticsearchError(kibanaLike, MAPPER));
    }

    @Test
    void aSnapshotAlreadyDeletedIsNotAnError() {
        io.camunda.blueberry.exception.OperationException missing = io.camunda.blueberry.exception.OperationException.getInstanceFromCode(
                io.camunda.blueberry.exception.OperationException.BLUEBERRYERRORCODE.NO_BACKUPID,
                "Elasticsearch restore failed", "Elasticsearch DELETE http://localhost:9200/_snapshot/camunda/x failed: 404 Not Found: {\"error\":{\"type\":\"snapshot_missing_exception\"}}");
        assertTrue(ElasticSearchConnect.isSnapshotMissing(missing));
        assertFalse(ElasticSearchConnect.isSnapshotMissing(io.camunda.blueberry.exception.OperationException.getInstanceFromCode(
                io.camunda.blueberry.exception.OperationException.BLUEBERRYERRORCODE.NO_BACKUPID, "Elasticsearch restore failed", "connection refused")));
    }

    @Test
    void hasTopLevelElasticsearchErrorDetectsTopLevelErrorObject() {
        String esError = "{\"error\":{\"type\":\"index_not_found_exception\",\"reason\":\"no such index\"}}";
        assertTrue(ElasticSearchConnect.hasTopLevelElasticsearchError(esError, MAPPER));
    }

    @Test
    void hasTopLevelElasticsearchErrorIgnoresLargeSuccessfulIndexTemplatePayload() {
        String largeId = "202509021633";
        String body = "{\"index_templates\":[{\"name\":\"camunda_zeebe\",\"index_template\":{}}],\"backup_marker\":" + largeId + "}";
        assertFalse(ElasticSearchConnect.hasTopLevelElasticsearchError(body, MAPPER));
    }
}
