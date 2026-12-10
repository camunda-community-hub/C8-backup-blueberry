package io.camunda.blueberry.platform.rule;

import io.camunda.blueberry.config.BlueberryConfig;
import io.camunda.blueberry.connect.OperationResult;
import io.camunda.blueberry.connect.OptimizeConnect;
import io.camunda.blueberry.connect.secondary.ElasticSearchConnect;
import io.camunda.blueberry.platform.componentconfig.OptimizeParameter;
import io.camunda.blueberry.platform.componentconfig.OrchestrationParameter;
import io.camunda.blueberry.platform.componentconfig.Parameter;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Optimize defines a repository, and the repository exists in ElasticSearch
 */
@Component
public class RuleOptimizeRepository implements Rule {


    private final BlueberryConfig blueberryConfig;


    private final ElasticSearchConnect elasticSearchConnect;

    private final OrchestrationParameter orchestrationParameter;
    private final OptimizeParameter optimizeParameter;
    private final OptimizeConnect optimizeConnect;

    RuleOptimizeRepository(BlueberryConfig blueberryConfig, ElasticSearchConnect elasticSearchConnect,
                           OrchestrationParameter orchestrationParameter, OptimizeParameter optimizeParameter, OptimizeConnect optimizeConnect) {
        this.optimizeConnect = optimizeConnect;
        this.blueberryConfig = blueberryConfig;
        this.elasticSearchConnect = elasticSearchConnect;
        this.orchestrationParameter = orchestrationParameter;
        this.optimizeParameter = optimizeParameter;
    }

    @Override
    public boolean validRule() {
        // is Optimize in the cluster? The cluster answers first (its actuator), then blueberry.optimize.enabled
        return optimizeConnect.isActive();
    }

    @Override
    public String getName() {
        return "Optimize Repository";
    }

    @Override
    public String getExplanations() {
        return "When Optimize is present in the cluster, it needs a repository name. Elasticsearch must define this repository, and map it to a valid container.The repository name and configuration may be defined in Blueberry, then Blueberry can create it for you.";
    }

    @Override
    public List<String> getUrlDocumentation() {
        return List.of();
    }


    @Override
    public RuleInfo check() {
        return operation(false);
    }

    @Override
    public RuleInfo configure() {
        return operation(true);
    }

    private RuleInfo operation(boolean execute) {

        boolean accessPodRepository = false;
        boolean accessElasticsearchRepository = false;
        boolean createElasticsearchRepository = false;


        // get the Pod description
        RuleInfo ruleInfo = new RuleInfo(this);

        if (!validRule()) {
            // Optimize is disabled or has no URL: nothing to check (the status would stay "in progress")
            ruleInfo.setStatus(RuleStatus.DEACTIVATED);
            return ruleInfo;
        }

        // ---------- First step, ask Optimize for the name of the repository
        ruleInfo.setStatus(RuleStatus.INPROGRESS);

        // The rule reads the actuator of Optimize again: Optimize may have started or stopped since the last load
        optimizeParameter.refresh();
        Parameter optimizeRepository = optimizeParameter.getParameter(OptimizeParameter.OPTIMIZE_REPOSITORY);
        ruleInfo.addDetails(optimizeRepository.getOrigin() == Parameter.Origin.ACTUATOR ? "Access RepositoryName exploring Optimize /actuator/env" : "Access RepositoryName exploring Blueberry configuration");

        String repositoryName = (String) optimizeRepository.getValue();
        ruleInfo.addActuatorEnvInfo(1, "Optimize", blueberryConfig.getOptimizeActuatorUrl() + "/actuator/env",
                optimizeParameter.getLoadResult(), optimizeRepository);

        if (repositoryName == null) {
            ruleInfo.setStatus(RuleStatus.FAILED);
        }

        ruleInfo.addVerificationsAssertBoolean(2, "Access pod repository, retrieve repository " + optimizeRepository.getHumanInformation(),
                repositoryName != null,
                optimizeRepository.getOriginCommand());


        //------------ Second step, verify if the repository exists in elasticSearch
        if (ruleInfo.inProgress()) {
            OperationResult operationResult = elasticSearchConnect.existRepository(repositoryName);
            accessElasticsearchRepository = operationResult.resultBoolean;
            ruleInfo.addVerificationsButWillBeFixed(3, "Check Elasticsearch repository " + optimizeRepository.getHumanInformation() + " :"
                            + operationResult.details,
                    accessElasticsearchRepository ? RuleStatus.CORRECT : RuleStatus.FAILED,
                    operationResult.command);

            // if the repository exist, then we stop the rule execution here
            if (accessElasticsearchRepository) {
                ruleInfo.addDetails("Repository exist in Elastic search");
            } else {
                // if we don't execute the rule, we stop here on a failure
                if (!execute) {
                    ruleInfo.addError("The snapshot repository [" + repositoryName + "] does not exist in Elasticsearch: use Configure to create it");
                    ruleInfo.setStatus(RuleStatus.FAILED);
                }
            }
        }


        // Third step, create the repository if asked
        if (execute && ruleInfo.inProgress()) {

            OperationResult operationResult = elasticSearchConnect.createRepository(repositoryName,
                    orchestrationParameter.getParameterString(OrchestrationParameter.CONTAINER_CONTAINERTYPE),
                    blueberryConfig.getOptimizeContainerBasePath());
            if (operationResult.success) {
                ruleInfo.addActivity(4, "Repository is created in ElasticSearch", RuleStatus.DONEWITHSUCCESS, operationResult.command);
            } else {
                ruleInfo.addError("Error when creating the repository in ElasticSearch :" + operationResult.details);
                ruleInfo.setStatus(RuleStatus.FAILED);
            }
            ruleInfo.addVerifications(5, "Check Elasticsearch repository " + optimizeRepository.getHumanInformation()
                            + " basePath[" + blueberryConfig.getOptimizeContainerBasePath()
                            + "] (config) " + operationResult.details,
                    operationResult.success ? RuleStatus.CORRECT : RuleStatus.FAILED,
                    operationResult.command);

        }

        // Still in progress at this point? All is OK then
        if (ruleInfo.inProgress()) {
            ruleInfo.setStatus(RuleStatus.CORRECT);
        }
        return ruleInfo;
    }

    private String getRepositoryByConfiguration(RuleInfo ruleInfo) {
        ruleInfo.addDetails("Access RepositoryName from Blueberry configuration");
        return blueberryConfig.getOptimizeRepository();
    }

    private String getRepositoryByOperateEnvironment(RuleInfo ruleInfo) {
        ruleInfo.addDetails("Access RepositoryName exploring Operate environment");
        return null;
    }

}


