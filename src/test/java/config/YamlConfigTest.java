package config;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class YamlConfigTest {
    @Test
    void hostEnvironmentOverrideUsesConfigFileLanFallback() {
        YamlConfig config = YamlConfig.loadConfig(Map.of("VOYAGE_HOST", "public-host"));

        assertEquals("public-host", config.server.HOST);
        assertEquals("public-host", config.server.LANHOST);
        assertEquals("127.0.0.1", config.server.LOCALHOST);
    }

    @Test
    void lanHostCanBeOverriddenSeparately() {
        YamlConfig config = YamlConfig.loadConfig(Map.of(
                "VOYAGE_HOST", "public-host",
                "VOYAGE_LANHOST", "lan-host"));

        assertEquals("public-host", config.server.HOST);
        assertEquals("lan-host", config.server.LANHOST);
    }
}
