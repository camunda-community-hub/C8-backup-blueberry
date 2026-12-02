package io.camunda.blueberry.platform.rule;

import io.camunda.blueberry.connect.OperationResult;
import io.camunda.blueberry.connect.secondary.ElasticSearchConnect;
import io.camunda.blueberry.platform.componentconfig.Parameter;

import java.util.List;

/**
 * The secondary storage can be a cluster of Elasticsearch or OpenSearch nodes, declared by CAMUNDA_DATA_SECONDARYSTORAGE_ELASTICSEARCH_URLS
 * (or _OPENSEARCH_URLS), or by blueberry.orchestrationConfig.secondaryStorage.elasticsearch.urls. The snapshot repository must exist on EACH node.
 * Shared by the rules that check a snapshot repository.
 */
final class ElasticsearchNodesCheck {

    private ElasticsearchNodesCheck() {
    }

    /**
     * Add one information "Check multiple Elasticsearch repository", then one verification per node. The rule can't create the repository
     * on a node: a missing repository is a failure, even for Configure.
     *
     * @param infoId         number of the information in the rule
     * @param nodesId        number of the verification of the nodes in the rule: the same for each node
     * @param urlsParameter  the parameter that gave the list of nodes (for its origin)
     * @param urls           the nodes
     * @param repositoryName the repository to find on each node
     */
    static void check(Rule.RuleInfo ruleInfo, int infoId, int nodesId, Parameter urlsParameter, List<String> urls, String repositoryName, ElasticSearchConnect elasticSearchConnect) {
        ruleInfo.addInfo(infoId, "Check multiple Elasticsearch repository", urlsParameter.getOriginCommand(),
                "The secondary storage has " + urls.size() + " Elasticsearch nodes " + urlsParameter.getHumanInformation()
                        + ": the repository [" + repositoryName + "] is checked on each of them.");

        int missing = 0;
        for (String url : urls) {
            OperationResult exist = elasticSearchConnect.existRepository(url, repositoryName);
            if (exist.resultBoolean) {
                ruleInfo.addVerifications(nodesId, "Elasticsearch [" + url + "]: repository [" + repositoryName + "] exists" + exist.details,
                        Rule.RuleStatus.CORRECT, exist.command);
            } else {
                missing++;
                ruleInfo.addVerificationsWithError(nodesId, "Elasticsearch [" + url + "]: repository [" + repositoryName + "] is not available",
                        Rule.RuleStatus.FAILED, exist.command, exist.details);
            }
        }
        if (missing > 0) {
            ruleInfo.addError("The snapshot repository [" + repositoryName + "] is missing on " + missing + " of the " + urls.size()
                    + " Elasticsearch nodes: create it on each node (Blueberry can't create it on several nodes)");
            ruleInfo.setStatus(Rule.RuleStatus.FAILED);
        }
    }
}
