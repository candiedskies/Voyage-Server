package config;

import com.esotericsoftware.yamlbeans.YamlReader;
import constants.string.CharsetConstants;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;


public class YamlConfig {
    public static final String CONFIG_FILE_NAME = "config.yaml";
    public static final YamlConfig config = loadConfig();

    public List<WorldConfig> worlds;
    public ServerConfig server;

    private static YamlConfig loadConfig() {
        return loadConfig(System.getenv());
    }

    static YamlConfig loadConfig(Map<String, String> environment) {
        try {
            YamlReader reader = new YamlReader(Files.newBufferedReader(Path.of(CONFIG_FILE_NAME), CharsetConstants.CHARSET));
            YamlConfig config = reader.read(YamlConfig.class);
            reader.close();
            applyEnvironmentOverrides(config.server, environment);
            return config;
        } catch (FileNotFoundException e) {
            throw new RuntimeException("Could not read config file " + YamlConfig.CONFIG_FILE_NAME + ": " + e.getMessage());
        } catch (IOException e) {
            throw new RuntimeException("Could not successfully parse config file " + YamlConfig.CONFIG_FILE_NAME + ": " + e.getMessage());
        }
    }

    private static void applyEnvironmentOverrides(ServerConfig server) {
        applyEnvironmentOverrides(server, System.getenv());
    }

    static void applyEnvironmentOverrides(ServerConfig server, Map<String, String> environment) {
        server.HOST = environmentOverride("VOYAGE_HOST", server.HOST, environment);
        server.LANHOST = environmentOverride("VOYAGE_LANHOST", server.LANHOST, environment);
        server.LOCALHOST = environmentOverride("VOYAGE_LOCALHOST", server.LOCALHOST, environment);
        if (server.LANHOST == null || server.LANHOST.isBlank()) {
            server.LANHOST = server.HOST;
        }
    }

    private static String environmentOverride(String name, String configuredValue, Map<String, String> environment) {
        String value = environment.get(name);
        return value == null || value.isBlank() ? configuredValue : value.trim();
    }
}
