package com.poc.reconciliation.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConductorConfigTest {

    @Test
    void parsesExportedAndUnexportedDotEnvEntries(@TempDir Path tempDir) throws IOException {
        Path envFile = tempDir.resolve(".env");
        Files.writeString(envFile, """
                # comment line
                export CONDUCTOR_SERVER_URL="https://developer.orkescloud.com/api/"
                CONDUCTOR_AUTH_KEY='my-key-id'
                CONDUCTOR_AUTH_SECRET=my-secret
                """);

        Map<String, String> parsed = ConductorConfig.loadDotEnv(envFile);
        assertEquals("https://developer.orkescloud.com/api/", parsed.get("CONDUCTOR_SERVER_URL"));
        assertEquals("my-key-id", parsed.get("CONDUCTOR_AUTH_KEY"));
        assertEquals("my-secret", parsed.get("CONDUCTOR_AUTH_SECRET"));
    }

    @Test
    void normalizesServerUrlAndValidatesCredentialPair() {
        ConductorConfig withAuth = new ConductorConfig("https://developer.orkescloud.com", "k", "s");
        assertEquals("https://developer.orkescloud.com/api", withAuth.getServerUrl());
        assertTrue(withAuth.isAuthEnabled());

        ConductorConfig noAuth = new ConductorConfig("http://localhost:8080/api/", null, null);
        assertEquals("http://localhost:8080/api", noAuth.getServerUrl());
        assertFalse(noAuth.isAuthEnabled());

        assertThrows(IllegalStateException.class, () -> new ConductorConfig(null, "k", "s"));
        assertThrows(IllegalStateException.class, () -> new ConductorConfig("http://localhost:8080", "k", null));
    }
}

