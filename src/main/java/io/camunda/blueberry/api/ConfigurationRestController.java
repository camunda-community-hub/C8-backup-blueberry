package io.camunda.blueberry.api;


import io.camunda.blueberry.platform.PlatformManager;
import io.camunda.blueberry.platform.RepositoryInformation;
import io.camunda.blueberry.platform.rule.Rule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("blueberry")

public class ConfigurationRestController {

    Logger logger = LoggerFactory.getLogger(ConfigurationRestController.class);

    @Autowired
    private PlatformManager platformManager;

    @Autowired
    private RepositoryInformation repositoryInformation;

    /**
     * The Elasticsearch repositories of the components: the name of the component, the value in the configuration
     * of blueberry (the one used by the backup and the restore), and the value read in the cluster.
     * An empty "cluster" means that the component does not expose the "env" of its actuator.
     *
     * @return for example [{"name": "operate", "configuration": "operaterepository", "cluster": ""}]
     */
    @GetMapping(value = "/api/configuration/repositories", produces = "application/json")
    public List<RepositoryInformation.Repository> repositories() {
        return repositoryInformation.list();
    }

    /**
     * The list of the rules, without any check: the page displays it at once, then replaces it with the result of the check.
     * Same structure as {@link #check()}, with the name of the rule (and its explanations, which do not need a check): the status,
     * the details, the errors and the verifications are empty. The order is the one of the check, always the same.
     */
    @GetMapping(value = "/api/configuration/rules", produces = "application/json")
    public List<Map<String, Object>> rules() {
        return platformManager.getOrderedRules().stream()
                .map(rule -> Map.of("name", rule.getName(),
                        "ruleId", rule.getId(),
                        "valid", true,
                        "status", "",
                        "details", "",
                        "errors", "",
                        "explanations", rule.getExplanations() == null ? "" : rule.getExplanations(),
                        "urldocumentation", rule.getUrlDocumentation() == null ? List.of() : rule.getUrlDocumentation(),
                        "verifications", List.of()))
                .toList();
    }

    /**
     * Check the system
     * Does Zeebe declare a container? A Type storage?
     * Does Elasticsearch as repository for each component for Optimize?
     *
     * @return
     */
    @GetMapping(value = "/api/configuration/check", produces = "application/json")
    public List<Map<String, Object>> check() {
        try {
            logger.debug("Rest [/api/configuration/check]");
            List<Rule.RuleInfo> listRules = platformManager.checkAllRules();
            logger.info("End Rest [/api/platform/check] {} rules", listRules.size());
            return listRules.stream()
                    .sorted(Comparator.comparing(Rule.RuleInfo::getName)) // Sort by name
                    .map(ruleInfo -> {
                        Map<String, Object> info = Map.of("name", ruleInfo.getName(),
                                "ruleId", ruleInfo.getRuleId(),
                                "valid", ruleInfo.isValid(),
                                "status", ruleInfo.getStatus().toString(),
                                "details", ruleInfo.getDetails(),
                                "errors", ruleInfo.getErrors(),
                                "explanations", ruleInfo.getRule().getExplanations(),
                                "urldocumentation", ruleInfo.getRule().getUrlDocumentation(),
                                "verifications", ruleInfo.getListVerifications()
                                        .stream()
                                        .map(tuple -> {
                                            return Map.of(
                                                    "action", tuple.action() == null ? "" : tuple.action(),
                                                    "activity", tuple.activity() == null ? "" : tuple.activity(),
                                                    "actionStatus", tuple.actionStatus().toString(),
                                                    "command", tuple.command() == null ? "" : tuple.command(),
                                                    "error", tuple.error() == null ? "" : tuple.error(),
                                                    "configuration", tuple.configuration() == null ? "" : tuple.configuration(),
                                                    "verificationId", tuple.verificationId()
                                            );
                                        })
                                        .toList());
                        return info;
                    })
                    .toList();
        } catch (Exception e) {
            logger.error("configurationCheck error: ", e);
            throw new RuntimeException(e);
        }
    }

    @PostMapping(value = "/api/configuration/configure", produces = "application/json")
    public List<Map<String, Object>> configure() {

        try {
            logger.debug("Rest [/api/configuration/check]");
            List<Rule.RuleInfo> listRules = platformManager.configure();
            logger.info("End Rest [/api/platform/configure] {} rules", listRules.size());
            return listRules.stream()
                    .sorted(Comparator.comparing(Rule.RuleInfo::getName)) // Sort by name
                    .map(ruleInfo -> {
                        Map<String, Object> info = Map.of("name", ruleInfo.getName(),
                                "ruleId", ruleInfo.getRuleId(),
                                "valid", ruleInfo.isValid(),
                                "status", ruleInfo.getStatus().toString(),
                                "details", ruleInfo.getDetails(),
                                "errors", ruleInfo.getErrors(),
                                "explanations", ruleInfo.getRule().getExplanations(),
                                "urldocumentation", ruleInfo.getRule().getUrlDocumentation(),
                                "verifications", ruleInfo.getListVerifications()
                                        .stream()
                                        .map(tuple -> {
                                            return Map.of(
                                                    "action", tuple.action() == null ? "" : tuple.action(),
                                                    "activity", tuple.activity() == null ? "" : tuple.activity(),
                                                    "actionStatus", tuple.actionStatus().toString(),
                                                    "command", tuple.command() == null ? "" : tuple.command(),
                                                    "error", tuple.error() == null ? "" : tuple.error(),
                                                    "configuration", tuple.configuration() == null ? "" : tuple.configuration(),
                                                    "verificationId", tuple.verificationId()
                                            );
                                        })
                                        .toList());
                        return info;
                    })
                    .toList();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
