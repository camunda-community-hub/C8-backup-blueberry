package io.camunda.blueberry.connect.container;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContainerGCSCredentialsTest {

    private static StandardEnvironment env(Map<String, Object> properties) {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("test", properties));
        return environment;
    }

    private static void set(ContainerGCS container, String field, Object value) {
        try {
            java.lang.reflect.Field f = ContainerGCS.class.getDeclaredField(field);
            f.setAccessible(true);
            f.set(container, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void keyWrittenAsAStructureBecomesJson() {
        ContainerGCS container = new ContainerGCS(null);
        StandardEnvironment environment = env(Map.of("blueberry.orchestrationConfig.container.gcs.credentials.type", "service_account", "blueberry.orchestrationConfig.container.gcs.credentials.private_key_id", "abc", "blueberry.orchestrationConfig.container.gcs.credentials.private_key", "-----BEGIN\nline-----"));
        set(container, "environment", environment);
        set(container, "credentials", "");
        String json = container.credentialsJson();
        assertTrue(json.contains("\"type\":\"service_account\""), json);
        assertTrue(json.contains("\"private_key_id\":\"abc\""), json);
        assertTrue(json.contains("private_key\":"), json);
    }

    @Test
    void keyWrittenAsATextIsUsedAsIs() {
        ContainerGCS container = new ContainerGCS(null);
        set(container, "environment", env(Map.of()));
        set(container, "credentials", " {\"type\":\"service_account\"} ");
        assertEquals("{\"type\":\"service_account\"}", container.credentialsJson());
    }

    @Test
    void noKeyNoJson() {
        ContainerGCS container = new ContainerGCS(null);
        set(container, "environment", env(Map.of()));
        set(container, "credentials", "");
        assertNull(container.credentialsJson());
    }
}
