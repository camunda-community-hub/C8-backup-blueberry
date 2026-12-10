package io.camunda.blueberry.platform.rule;

import io.camunda.blueberry.platform.componentconfig.Parameter;
import io.camunda.blueberry.platform.componentconfig.ParameterFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Rule
 */
public interface Rule {

    /**
     * Return if the rule is valid according the configuration. For example, if optimize is not present in the cluster, it's not necessary to verify a snapshoot is present for ZeebeRecord
     * @return
     */
    boolean validRule();


    String getName();

    /**
     * Return a description for each rule: why the rule need to be check? What is the motivation?
     * @return
     */
    String getExplanations();

    /**
     * A short identifier of the rule, calculated from its name: the first three letters of each word, the first one in upper case.
     * "Camunda Version" gives "CamVer", "Secondary storage" gives "SecSto". With the number of a verification, it gives the unique
     * reference of a check: "CamVer.1"
     */
    default String getId() {
        StringBuilder id = new StringBuilder();
        for (String word : getName().split("[^A-Za-z0-9]+")) {
            if (word.isEmpty()) {
                continue;
            }
            String start = word.substring(0, Math.min(3, word.length())).toLowerCase(java.util.Locale.ROOT);
            id.append(Character.toUpperCase(start.charAt(0))).append(start.substring(1));
        }
        return id.toString();
    }


    List<String> getUrlDocumentation();

    /* Check the rule */
    RuleInfo check();

    /**
     * Configure : run the configuration to create the environnement to run backups
     *
     * @return
     */
    RuleInfo configure();


    /**
     * INFO is only used on a verification: it gives an information, it is neither a success nor an error
     */
    enum RuleStatus {DEACTIVATED, CORRECT, FAILED, INPROGRESS, FAILEDBUTWILLBEFIXED, INFO, DONEWITHSUCCESS}


    /**
     * A rule is executed, and this is the information returned for this execution
     */
    class RuleInfo {
        /**
         * Helm values to expose env, with its values (the name is show-values, with a dash: show.values is ignored)
         */
        private static final String ENV_SHOW_VALUES_CONFIGURATION =
                "- name: management.endpoints.web.exposure.include\n"
                        + "  value: health, prometheus, loggers, usage-metrics, backups, env\n"
                        + "- name: management.endpoint.env.show-values\n"
                        + "  value: ALWAYS\n";
        private final Rule rule;
        private final StringBuilder details = new StringBuilder();
        private final StringBuilder errors = new StringBuilder();
        private final List<Tuple> listVerifications = new ArrayList();
        private boolean valid;
        private RuleStatus status = RuleStatus.INPROGRESS;

        public RuleInfo(Rule rule) {
            this.rule = rule;
        }

        public String getName() {
            return rule.getName();
        }

        /**
         * @return the identifier of the rule (see {@link Rule#getId()})
         */
        public String getRuleId() {
            return rule.getId();
        }

        public void addDetails(String details) {
            this.details.append(details + ";");
        }

        public void addError(String error) {
            this.errors.append(error + ";");
        }

        public String getDetails() {
            if (status == RuleStatus.DEACTIVATED) {
                return "The component is deactivated, check is not necessary.";
            }
            return details.toString();
        }

        public String getErrors() {
            return errors.toString();
        }

        public boolean isValid() {
            return valid;
        }

        public void setValid(boolean valid) {
            this.valid = valid;
        }

        public RuleStatus getStatus() {
            return status;
        }

        public void setStatus(RuleStatus status) {
            this.status = status;
        }

        public boolean inProgress() {
            return status == RuleStatus.INPROGRESS;
        }

        public List<Tuple> getListVerifications() {
            return listVerifications;
        }

        /*
         * Every verification has a verificationId: a number written in the code of the rule, unique in the rule. With the id of the rule,
         * it is the reference of the check ("CamVer.2"): to find in the code why a check failed, search the rule for this number.
         * The same verification done several times (a loop, the alternatives of one check) has the same number.
         */

        /**
         * Add activity. Saved in the listVerifications to keep the order.
         *
         * @param verificationId number of the verification in the rule
         * @param activity
         * @param actionStatus
         * @param command
         */
        public void addActivity(int verificationId, String activity, RuleStatus actionStatus, String command) {
            this.listVerifications.add(new Tuple(null, activity, actionStatus, command, null, null, verificationId));
        }

        public void addVerifications(int verificationId, String action, RuleStatus actionStatus, String command) {
            this.listVerifications.add(new Tuple(action, null, actionStatus, command, null, null, verificationId));
        }

        public void addVerificationsAssertBoolean(int verificationId, String action, boolean status, String command) {
            this.listVerifications.add(new Tuple(action, null, status ? RuleStatus.CORRECT : RuleStatus.FAILED, command, null, null, verificationId));
        }

        public void addVerificationsButWillBeFixed(int verificationId, String action, RuleStatus actionStatus, String command) {
            if (actionStatus.equals(RuleStatus.FAILED)) {
                actionStatus = RuleStatus.FAILEDBUTWILLBEFIXED;
            }
            this.listVerifications.add(new Tuple(action, null, actionStatus, command, null, null, verificationId));
        }

        /**
         * Same as addVerifications, with an error message shown under the action
         */
        public void addVerificationsWithError(int verificationId, String action, RuleStatus actionStatus, String command, String error) {
            this.listVerifications.add(new Tuple(action, null, actionStatus, command, error, null, verificationId));
        }

        /**
         * Same as addVerificationsWithError, with a configuration to apply (a Helm values or a YAML example):
         * displayed in a box under the error
         */
        public void addVerificationsWithError(int verificationId, String action, RuleStatus actionStatus, String command, String error,
                                              String configuration) {
            this.listVerifications.add(new Tuple(action, null, actionStatus, command, error, configuration, verificationId));
        }

        /**
         * Add an information line (status INFO): it does not change the status of the rule
         */
        public void addInfo(int verificationId, String action, String command, String message) {
            this.listVerifications.add(new Tuple(action, null, RuleStatus.INFO, command, message, null, verificationId));
        }

        /**
         * Same as addInfo, with a configuration to apply
         */
        public void addInfo(int verificationId, String action, String command, String message, String configuration) {
            this.listVerifications.add(new Tuple(action, null, RuleStatus.INFO, command, message, configuration, verificationId));
        }

        /**
         * Give the result of the access to /actuator/env: is it possible to read the repository name from the component,
         * and where the value used by the rule comes from
         *
         * @param envUrl     url of /actuator/env of the component
         * @param result     what the load of the component gave (the actuator reachable, its values hidden)
         * @param repository the parameter of the repository used by the rule: its value and where it comes from
         */
        public void addActuatorEnvInfo(int verificationId, String componentName, String envUrl, ParameterFactory.LoadResult result,
                                       Parameter repository) {
            String action = "Access the actuator " + envUrl;
            String repositoryName = repository.getHumanInformation();
            if (repository.getOrigin() == Parameter.Origin.ACTUATOR) {
                // Everything works: this is a success, not an information
                addVerificationsWithError(verificationId, action, RuleStatus.CORRECT, envUrl,
                        "Can access the actuator. The repository name " + repositoryName + " is read from " + componentName + ".");
            } else if (result.masked()) {
                addInfo(verificationId, action, envUrl,
                        "Can access the actuator, but " + componentName + " hides the values of env (******). "
                                + "The repository name " + repositoryName + " comes from the blueberry configuration. "
                                + "To read it from the component, set management.endpoint.env.show-values to ALWAYS "
                                + "(in the Helm values, in the 'env' of the '" + componentName.toLowerCase() + "' section):",
                        ENV_SHOW_VALUES_CONFIGURATION);
            } else if (result.reachable()) {
                addInfo(verificationId, action, envUrl,
                        "Can access the actuator, but the variable of the repository name is not defined in " + componentName
                                + ". The repository name " + repositoryName + " comes from the blueberry configuration.");
            } else {
                addInfo(verificationId, action, envUrl,
                        "Can't access the actuator (it is optional). The repository name " + repositoryName
                                + " comes from the blueberry configuration. Expose 'env' on " + componentName
                                + " to read the value from the component (in the Helm values, in the 'env' of the '"
                                + componentName.toLowerCase() + "' section):",
                        ENV_SHOW_VALUES_CONFIGURATION
                                + "- name: management.endpoint.env.access\n  value: unrestricted");
            }
        }

        public Rule getRule() {
            return this.rule;
        }

        /**
         * One verification of a rule
         *
         * @param verificationId number of the verification in its rule, written in the code of the rule (see addVerifications)
         * @param error          explanation of a failure, or an information
         * @param configuration  configuration to apply (Helm values, YAML), displayed in a box. Null if none
         */
        public record Tuple(String action, String activity, RuleStatus actionStatus, String command, String error,
                            String configuration, int verificationId) {
        }
    }
}