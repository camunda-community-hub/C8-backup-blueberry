package io.camunda.blueberry.connect.secondary;

import io.camunda.blueberry.config.BlueberryConfig;
import io.camunda.blueberry.exception.OperationException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The same Elasticsearch holds the indices of the secondary storage, of the Zeebe records and of Optimize: each family is searched by its prefix
 */
class ElasticSearchPrefixTest {

    private static final List<String> INDICES = List.of(
            "operate-list-view-8.3.0_", "tasklist-task-8.8.0_", "camunda-authorization-8.8.0_",
            "zeebe-record_process_8.10.0_2026-12-03", "zeebe-record_job_8.10.0_2026-12-03",
            "optimize-process-instance_v8", "optimize-index-version",
            ".kibana", "other-index");

    private static ElasticSearchConnect connect() {
        return new ElasticSearchConnect(new BlueberryConfig(), null, null, null) {
            @Override
            List<String> listAllIndices() {
                return INDICES;
            }
        };
    }

    @Test
    void theIndicesOfTheSecondaryStorageDoNotContainTheZeebeRecordsNorOptimize() throws Exception {
        List<String> secondary = connect().listSecondaryIndices();

        assertEquals(List.of("operate-list-view-8.3.0_", "tasklist-task-8.8.0_", "camunda-authorization-8.8.0_"), secondary);
    }

    @Test
    void aPrefixAndAFilterSelectOneFamily() throws Exception {
        ElasticSearchConnect connect = connect();

        assertEquals(List.of("zeebe-record_process_8.10.0_2026-12-03", "zeebe-record_job_8.10.0_2026-12-03"), connect.listIndices("zeebe-record", null));
        assertEquals(List.of("optimize-process-instance_v8", "optimize-index-version"), connect.listIndices("optimize", null));
        assertEquals(List.of("optimize-index-version"), connect.listIndices("optimize", name -> name.contains("version")));
        // the system indices are never given
        assertFalse(connect.listIndices("", null).contains(".kibana"));
    }

    @Test
    void theDefaultPrefixes() {
        ElasticSearchConnect connect = connect();

        assertEquals("", connect.secondaryPrefix());
        assertEquals("zeebe-record", connect.zeebeRecordPrefix());
        assertEquals("optimize", connect.optimizePrefix());
    }

    @Test
    void theSnapshotsOfOptimizeAndOfTheZeebeRecords() throws OperationException {
        Map<String, List<String>> names = Map.of("repo", List.of(
                "camunda_webapps_5_8.10.0_part_1_of_1",
                "camunda_optimize_5_8.10.0_part_1_of_2", "camunda_optimize_5_8.10.0_part_2_of_2",
                "camunda_zeebe_records_backup_5", "camunda_optimize_6_8.10.0_part_1_of_1"));

        List<ElasticsearchSnapshotPlan.Planned> plan = ElasticsearchSnapshotPlan.planOptimize(5, names);

        assertEquals(List.of("camunda_optimize_5_8.10.0_part_1_of_2", "camunda_optimize_5_8.10.0_part_2_of_2", "camunda_zeebe_records_backup_5"),
                plan.stream().map(ElasticsearchSnapshotPlan.Planned::name).toList());
    }

    @Test
    void theRestoreOfOptimizeNeedsItsSnapshotsAndTheZeebeRecords() {
        // the snapshots of Operate only (a database as secondary storage has none): Optimize can't be restored
        assertThrows(OperationException.class, () -> ElasticsearchSnapshotPlan.planOptimize(5,
                Map.of("repo", List.of("camunda_webapps_5_8.10.0_part_1_of_1"))));
        // no Zeebe records
        assertThrows(OperationException.class, () -> ElasticsearchSnapshotPlan.planOptimize(5,
                Map.of("repo", List.of("camunda_optimize_5_8.10.0_part_1_of_1"))));
    }
}
