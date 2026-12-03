package io.camunda.blueberry.platform.componentconfig;

import io.camunda.blueberry.config.BlueberryConfig;
import io.camunda.blueberry.connect.BackupConnectInt;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ParameterFactory is generic: it loads the parameters of any component and keeps them by component.
 */
class ParameterFactoryTest {

    private static final Map<String, Object> CONFIG = Map.of(
            "blueberry.orchestrationConfig.backupSchedule", "PT10M",
            "blueberry.optimize.optimizeRepository", "optimizerepository");

    /**
     * The answer of the actuator can be changed between two loads; the urls asked are recorded
     */
    private static class FakeActuator extends AccessActuator {
        AccessActuator.Result answer;
        final List<String> urls = new ArrayList<>();

        FakeActuator(AccessActuator.Result answer) {
            super(new BlueberryConfig(), null);
            this.answer = answer;
        }

        @Override
        protected Result readEnvironment(String url, Map<String, List<String>> wanted) {
            urls.add(url);
            return answer;
        }
    }

    private static ParameterFactory values(FakeActuator actuator) {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("test", CONFIG));
        return new ParameterFactory(actuator, environment);
    }

    private static void loadZeebe(ParameterFactory values) {
        values.loadParameterViaActuator(BackupConnectInt.COMPONENT.ZEEBE, OrchestrationParameter.PARAMETERS,
                "http://zeebe:9600/actuator/env", OrchestrationParameter.CONFIG_PREFIX);
    }

    @Test
    void theActuatorFirstThenTheConfigurationOfTheComponent() {
        FakeActuator actuator = new FakeActuator(new AccessActuator.Result(true, false, Map.of("backupContinuous", "true"), ""));
        ParameterFactory values = values(actuator);

        ParameterFactory.LoadResult load = values.loadParameterViaActuator(BackupConnectInt.COMPONENT.ZEEBE, OrchestrationParameter.PARAMETERS,
                "http://zeebe:9600/actuator/env", OrchestrationParameter.CONFIG_PREFIX);

        assertEquals(List.of("http://zeebe:9600/actuator/env"), actuator.urls);
        assertTrue(load.reachable());
        assertEquals("true", values.getParameterString(BackupConnectInt.COMPONENT.ZEEBE, OrchestrationParameter.BACKUP_CONTINUOUS));
        assertEquals(Parameter.Origin.ACTUATOR, values.getParameter(BackupConnectInt.COMPONENT.ZEEBE, OrchestrationParameter.BACKUP_CONTINUOUS).getOrigin());
        // not given by the actuator: the configuration, under the prefix of the component
        assertEquals("PT10M", values.getParameterString(BackupConnectInt.COMPONENT.ZEEBE, OrchestrationParameter.BACKUP_SCHEDULE));
        assertEquals(Parameter.Origin.CONFIG, values.getParameter(BackupConnectInt.COMPONENT.ZEEBE, OrchestrationParameter.BACKUP_SCHEDULE).getOrigin());
        // given by nobody
        assertNull(values.getParameterValue(BackupConnectInt.COMPONENT.ZEEBE, OrchestrationParameter.BACKUP_RETENTION_WINDOW));
        // by name too
        assertEquals("true", values.getParameterString(BackupConnectInt.COMPONENT.ZEEBE, "backupContinuous"));
        // the origin to display as the command of a verification
        assertTrue(values.getParameter(BackupConnectInt.COMPONENT.ZEEBE, OrchestrationParameter.BACKUP_CONTINUOUS).getOriginCommand().startsWith("actuator:"));
        assertTrue(values.getParameter(BackupConnectInt.COMPONENT.ZEEBE, OrchestrationParameter.BACKUP_SCHEDULE).getOriginCommand().startsWith("config:"));
    }

    @Test
    void everythingLoadedIsKeptByComponent() {
        FakeActuator actuator = new FakeActuator(new AccessActuator.Result(true, false, Map.of("optimize.optimizeRepository", "fromoptimize"), ""));
        ParameterFactory values = values(actuator);

        loadZeebe(values);
        values.loadParameterViaActuator(BackupConnectInt.COMPONENT.OPTIMIZE, OptimizeParameter.PARAMETERS,
                "http://optimize:8092/actuator/env", OptimizeParameter.CONFIG_PREFIX);

        // loading Optimize did not erase the parameters of Zeebe
        assertEquals("PT10M", values.getParameterString(BackupConnectInt.COMPONENT.ZEEBE, OrchestrationParameter.BACKUP_SCHEDULE));
        assertEquals("fromoptimize", values.getParameterString(BackupConnectInt.COMPONENT.OPTIMIZE, OptimizeParameter.OPTIMIZE_REPOSITORY));
        assertEquals(OrchestrationParameter.PARAMETERS.size(), values.getParameters(BackupConnectInt.COMPONENT.ZEEBE).size());
        assertEquals(OptimizeParameter.PARAMETERS.size(), values.getParameters(BackupConnectInt.COMPONENT.OPTIMIZE).size());
        assertEquals(OrchestrationParameter.PARAMETERS.size() + OptimizeParameter.PARAMETERS.size(), values.getParameters().size());
    }

    @Test
    void aNewLoadReplacesTheParametersOfItsComponent() {
        FakeActuator actuator = new FakeActuator(new AccessActuator.Result(true, false, Map.of("backupContinuous", "true"), ""));
        ParameterFactory values = values(actuator);
        loadZeebe(values);
        assertEquals("true", values.getParameterString(BackupConnectInt.COMPONENT.ZEEBE, OrchestrationParameter.BACKUP_CONTINUOUS));

        // the actuator does not answer any more: the value of the actuator is gone
        actuator.answer = new AccessActuator.Result(false, false, Map.of(), "down");
        loadZeebe(values);
        assertEquals("", values.getParameterString(BackupConnectInt.COMPONENT.ZEEBE, OrchestrationParameter.BACKUP_CONTINUOUS));
        assertEquals(Parameter.Origin.CONFIG, values.getParameter(BackupConnectInt.COMPONENT.ZEEBE, OrchestrationParameter.BACKUP_CONTINUOUS).getOrigin());
    }

    private static OptimizeParameter optimize(FakeActuator actuator) throws Exception {
        BlueberryConfig config = new BlueberryConfig();
        java.lang.reflect.Field url = BlueberryConfig.class.getDeclaredField("optimizeActuatorUrl");
        url.setAccessible(true);
        url.set(config, "http://optimize:8092");
        return new OptimizeParameter(values(actuator), config);
    }

    @Test
    void optimizeLoadsItsParametersOnTheFirstCall() throws Exception {
        FakeActuator actuator = new FakeActuator(new AccessActuator.Result(true, false, Map.of("optimize.optimizeRepository", "fromoptimize"), ""));
        OptimizeParameter optimize = optimize(actuator);

        Parameter repository = optimize.getParameter(OptimizeParameter.OPTIMIZE_REPOSITORY);

        assertEquals(List.of("http://optimize:8092/actuator/env"), actuator.urls);
        assertEquals("fromoptimize", repository.getValue());
        assertEquals(Parameter.Origin.ACTUATOR, repository.getOrigin());
        assertTrue(optimize.getLoadResult().reachable());

        // the component is in the cache now: no new load
        optimize.getParameter(OptimizeParameter.OPTIMIZE_REPOSITORY);
        assertEquals(1, actuator.urls.size());

        // refresh() loads only when the component is not in the cache
        optimize.refresh();
        assertEquals(1, actuator.urls.size());
    }

    @Test
    void optimizeFallsBackOnTheConfigurationOfBlueberry() throws Exception {
        FakeActuator actuator = new FakeActuator(new AccessActuator.Result(false, false, Map.of(), "503"));
        OptimizeParameter optimize = optimize(actuator);

        Parameter repository = optimize.getParameter(OptimizeParameter.OPTIMIZE_REPOSITORY);

        assertEquals(Parameter.Origin.CONFIG, repository.getOrigin());
        assertEquals("optimizerepository", repository.getValue());
        assertFalse(optimize.getLoadResult().reachable());
        assertEquals("[optimizerepository] source config-(optimize.optimizeRepository)", repository.getHumanInformation());
    }
}
