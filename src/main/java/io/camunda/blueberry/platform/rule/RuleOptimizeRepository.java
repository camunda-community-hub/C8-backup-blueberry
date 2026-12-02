package io.camunda.blueberry.platform.rule;

import io.camunda.blueberry.platform.componentconfig.OptimizeParameter;
import io.camunda.blueberry.platform.componentconfig.OrchestrationParameter;

import io.camunda.blueberry.config.BlueberryConfig;
import io.camunda.blueberry.connect.BackupComponentInt;
import io.camunda.blueberry.connect.OperationResult;
import io.camunda.blueberry.connect.OptimizeConnect;
import io.camunda.blueberry.connect.secondary.ElasticSearchConnect;
import io.camunda.blueberry.exception.CommunicationException;
import io.camunda.blueberry.platform.componentconfig.ParameterValue;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Optimize defines a repository, and the repository exists in ElasticSearch
 */
@Component
public class RuleOptimizeRepository implements Rule {


    private final BlueberryConfig blueberryConfig;


    private final ElasticSearchConnect elasticSearchConnect;

    private final ParameterValue parameterValue;
    private final OptimizeConnect optimizeConnect;

    RuleOptimizeRepository(BlueberryConfig blueberryConfig, ElasticSearchConnect elasticSearchConnect,
                           ParameterValue parameterValue, OptimizeConnect optimizeConnect) {
        this.optimizeConnect = optimizeConnect;
        this.blueberryConfig = blueberryConfig;
        this.elasticSearchConnect = elasticSearchConnect;
        this.parameterValue = parameterValue;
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

    public String getExplanations() {
        return "Optimize must define a repository name. Elastsearch must define this repository, and map it to a valid container.";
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

        ParameterValue.ResultParameter resultParameter;
        try {
            resultParameter = accessParameters();
        } catch (CommunicationException e) {
            ruleInfo.addError("Access RepositoryName exploring Optimize /actuator/env failed: can't connect Optimize");
            ruleInfo.setStatus(RuleStatus.FAILED);
            return ruleInfo;
        }
        ruleInfo.addDetails(resultParameter.accessActuator ? "Access RepositoryName exploring Optimize /actuator/env" : "Access RepositoryName exploring Blueberry configuration");

        String optimizeRepository = (String) resultParameter.parameters.get(OptimizeParameter.OPTIMIZE_REPOSITORY.name());
        ruleInfo.addActuatorEnvInfo("Optimize", blueberryConfig.getOptimizeActuatorUrl() + "/actuator/env",
                resultParameter, optimizeRepository);

        if (optimizeRepository == null) {
            ruleInfo.setStatus(RuleStatus.FAILED);
        }

        String repositoryOrigin = resultParameter.accessActuator ? "actuator" : "config";
        ruleInfo.addVerificationsAssertBoolean("Access pod repository, retrieve repository [" + optimizeRepository + "] (" + repositoryOrigin + ")",
                optimizeRepository != null,
                OptimizeParameter.OPTIMIZE_REPOSITORY.origin(resultParameter.accessActuator));


        //------------ Second step, verify if the repository exists in elasticSearch
        if (ruleInfo.inProgress()) {
            OperationResult operationResult = elasticSearchConnect.existRepository(optimizeRepository);
            accessElasticsearchRepository = operationResult.resultBoolean;
            ruleInfo.addVerificationsButWillBeFixed("Check Elasticsearch repository [" + optimizeRepository + "] (" + repositoryOrigin + ") :"
                            + operationResult.details,
                    accessElasticsearchRepository ? RuleStatus.CORRECT : RuleStatus.FAILED,
                    operationResult.command);

            // if the repository exist, then we stop the rule execution here
            if (accessElasticsearchRepository) {
                ruleInfo.addDetails("Repository exist in Elastic search");
            } else {
                // if we don't execute the rule, we stop here on a failure
                if (!execute) {
                    ruleInfo.addError("The snapshot repository [" + optimizeRepository + "] does not exist in Elasticsearch: use Configure to create it");
                    ruleInfo.setStatus(RuleStatus.FAILED);
                }
            }
        }


        // Third step, create the repository if asked
        if (execute && ruleInfo.inProgress()) {

            OperationResult operationResult = elasticSearchConnect.createRepository(optimizeRepository,
                    parameterValue.getParameterString(OrchestrationParameter.CONTAINER_CONTAINERTYPE),
                    blueberryConfig.getOptimizeContainerBasePath());
            if (operationResult.success) {
                ruleInfo.addActivity("Repository is created in ElasticSearch", RuleStatus.DONEWITHSUCCESS, operationResult.command);
            } else {
                ruleInfo.addError("Error when creating the repository in ElasticSearch :" + operationResult.details);
                ruleInfo.setStatus(RuleStatus.FAILED);
            }
            ruleInfo.addVerifications("Check Elasticsearch repository [" + optimizeRepository
                            + "] (" + repositoryOrigin + ") basePath[" + blueberryConfig.getOptimizeContainerBasePath()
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

    public ParameterValue.ResultParameter accessParameters() throws CommunicationException {
        try {
            return parameterValue.loadParameterViaActuator(BackupComponentInt.COMPONENT.OPTIMIZE,
                    List.of(OptimizeParameter.OPTIMIZE_REPOSITORY), blueberryConfig.getOptimizeActuatorUrl() + "/actuator/env");
        } catch (CommunicationException e) {
            ParameterValue.ResultParameter resultParameter = new ParameterValue.ResultParameter();
            resultParameter.accessActuator = false;
            resultParameter.parameters.put(OptimizeParameter.OPTIMIZE_REPOSITORY.name(), blueberryConfig.getOptimizeRepository());
            return resultParameter;
        }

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


