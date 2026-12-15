package com.poc.reconciliation.config;

import io.orkes.conductor.client.ApiClient;
import io.orkes.conductor.client.OrkesClients;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads Orkes Conductor connection settings from environment variables (with {@code .env} fallback)
 * and constructs configured {@link ApiClient} and {@link OrkesClients} instances.
 */
public final class ConductorConfig {

    private static final Logger log = LoggerFactory.getLogger(ConductorConfig.class);

    public static final String ENV_SERVER_URL = "CONDUCTOR_SERVER_URL";
    public static final String ENV_AUTH_KEY = "CONDUCTOR_AUTH_KEY";
    public static final String ENV_AUTH_SECRET = "CONDUCTOR_AUTH_SECRET";

    private final String serverUrl;
    private final String authKey;
    private final String authSecret;

    public ConductorConfig(String serverUrl, String authKey, String authSecret) {
        if (isBlank(serverUrl)) {
            throw new IllegalStateException(
                    "Missing CONDUCTOR_SERVER_URL. Set it in environment variables or in .env");
        }
        boolean hasKey = !isBlank(authKey);
        boolean hasSecret = !isBlank(authSecret);
        if (hasKey != hasSecret) {
            throw new IllegalStateException(
                    "Both CONDUCTOR_AUTH_KEY and CONDUCTOR_AUTH_SECRET must be set together");
        }
        this.serverUrl = normalizeServerUrl(serverUrl.trim());
        this.authKey = hasKey ? authKey.trim() : null;
        this.authSecret = hasSecret ? authSecret.trim() : null;
    }

    /**
     * Resolves configuration from process environment variables, falling back to {@code .env}
     * in the current working directory when any variable is unset.
     */
    public static ConductorConfig fromEnvironment() {
        return fromEnvironment(Path.of(".env"));
    }

    static ConductorConfig fromEnvironment(Path dotEnvPath) {
        Map<String, String> dotEnv = loadDotEnv(dotEnvPath);
        String serverUrl = firstNonBlank(System.getenv(ENV_SERVER_URL), dotEnv.get(ENV_SERVER_URL));
        String authKey = firstNonBlank(System.getenv(ENV_AUTH_KEY), dotEnv.get(ENV_AUTH_KEY));
        String authSecret = firstNonBlank(System.getenv(ENV_AUTH_SECRET), dotEnv.get(ENV_AUTH_SECRET));
        return new ConductorConfig(serverUrl, authKey, authSecret);
    }

    /**
     * Builds an authenticated {@link ApiClient} (or unauthenticated client when auth keys are omitted).
     */
    public ApiClient createApiClient() {
        if (authKey != null && authSecret != null) {
            log.info("Initializing Orkes ApiClient for {} using API key authentication", serverUrl);
            return new ApiClient(serverUrl, authKey, authSecret);
        }
        log.info("Initializing Conductor ApiClient for {} without API key authentication", serverUrl);
        return new ApiClient(serverUrl);
    }

    /**
     * Builds an {@link OrkesClients} container backed by a configured {@link ApiClient}.
     */
    public OrkesClients createOrkesClients() {
        return new OrkesClients(createApiClient());
    }

    public String getServerUrl() {
        return serverUrl;
    }

    public boolean isAuthEnabled() {
        return authKey != null && authSecret != null;
    }

    static Map<String, String> loadDotEnv(Path dotEnvPath) {
        Map<String, String> values = new HashMap<>();
        if (dotEnvPath == null || !Files.isRegularFile(dotEnvPath)) {
            return values;
        }
        try {
            List<String> lines = Files.readAllLines(dotEnvPath, StandardCharsets.UTF_8);
            for (String rawLine : lines) {
                String line = rawLine.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                if (line.startsWith("export ")) {
                    line = line.substring("export ".length()).trim();
                }
                int eqIdx = line.indexOf('=');
                if (eqIdx <= 0) {
                    continue;
                }
                String key = line.substring(0, eqIdx).trim();
                String val = stripSurroundingQuotes(line.substring(eqIdx + 1).trim());
                if (!key.isEmpty()) {
                    values.put(key, val);
                }
            }
        } catch (IOException e) {
            log.warn("Unable to read {}: {}", dotEnvPath, e.getMessage());
        }
        return values;
    }

    private static String normalizeServerUrl(String url) {
        String trimmed = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        return trimmed.endsWith("/api") ? trimmed : trimmed + "/api";
    }

    private static String stripSurroundingQuotes(String value) {
        if (value.length() >= 2) {
            char first = value.charAt(0);
            char last = value.charAt(value.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return value.substring(1, value.length() - 1);
            }
        }
        return value;
    }

    private static String firstNonBlank(String primary, String fallback) {
        return !isBlank(primary) ? primary : fallback;
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}

