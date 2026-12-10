package io.camunda.blueberry.platform.rule;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RuleIdTest {

    private static Rule rule(String name) {
        return new Rule() {
            public boolean validRule() {
                return true;
            }

            public String getDescription() {
                return "";
            }

            public String getName() {
                return name;
            }

            public String getExplanations() {
                return "";
            }

            public List<String> getUrlDocumentation() {
                return List.of();
            }

            public RuleInfo check() {
                return new RuleInfo(this);
            }

            public RuleInfo configure() {
                return check();
            }
        };
    }

    @Test
    void theIdIsTheStartOfEachWordOfTheName() {
        assertEquals("CamVer", rule("Camunda Version").getId());
        assertEquals("SecSto", rule("Secondary storage").getId());
        assertEquals("ZeeRecRep", rule("Zeebe Record Repository").getId());
        assertEquals("Zee", rule("Zeebe").getId());
    }

    @Test
    void theVerificationIdIsGivenByTheRuleAndKeptInTheTuple() {
        Rule.RuleInfo info = new Rule.RuleInfo(rule("Camunda Version"));

        info.addVerifications(1, "first", Rule.RuleStatus.CORRECT, "");
        info.addInfo(2, "second", "", "");
        info.addActivity(3, "third", Rule.RuleStatus.DONEWITHSUCCESS, "");
        info.addVerificationsWithError(4, "fourth", Rule.RuleStatus.FAILED, "", "error");
        info.addVerificationsAssertBoolean(5, "fifth", true, "");
        // the same verification done several times (a loop): the same id
        for (int i = 0; i < 3; i++) {
            info.addVerifications(6, "node " + i, Rule.RuleStatus.CORRECT, "");
        }

        assertEquals("CamVer", info.getRuleId());
        assertEquals(List.of(1, 2, 3, 4, 5, 6, 6, 6), info.getListVerifications().stream().map(Rule.RuleInfo.Tuple::verificationId).toList());
    }
}
