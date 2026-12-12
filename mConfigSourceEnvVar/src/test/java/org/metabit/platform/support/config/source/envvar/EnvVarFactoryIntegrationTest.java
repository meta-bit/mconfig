package org.metabit.platform.support.config.source.envvar;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.ConfigLocation;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.Configuration;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The env-var storage in a real factory, with real environment variables.
 * The variables are set by surefire (see this module's pom.xml), so the test needs no emulator
 * and does not depend on the machine it runs on.
 * <p>
 * The unit test {@link EnvVarConfigStorageTest} builds the SESSION location by hand; this test
 * checks that the storage takes part in a factory without that help, as the documentation promises:
 * "No code change is needed; env vars land in the SESSION scope".
 */
class EnvVarFactoryIntegrationTest
{
    private static final String COMPANY = "ACME";
    private static final String APP     = "demoApp";

    /** SESSION file below the working directory, which surefire places under target/ (see pom.xml). */
    private static Path sessionFile;

    /** before each test: a write by code must not carry over into the next test. */
    @BeforeEach
    void writeSessionFile() throws IOException
        {
        Path dir = Paths.get(System.getProperty("user.dir"), ".config", APP);
        Files.createDirectories(dir);
        sessionFile = dir.resolve("network.properties");
        Files.write(sessionFile, Arrays.asList(
                "server/host=from-session-file",
                "server/name=only-in-file"), StandardCharsets.UTF_8);
        }

    @AfterAll
    static void removeSessionFile() throws IOException
        {
        Files.deleteIfExists(sessionFile);
        }

    @Test
    void envVarStorageIsInTheSearchList()
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create(COMPANY, APP).build())
            {
            Configuration net = factory.getConfig("network");
            boolean found = false;
            for (ConfigLocation location : net.getSourceLocations())
                {
                if ((location.getScope() == ConfigScope.SESSION)
                        && "envvar".equals(((ConfigStorageLocation) location).getStorage().getProviderID()))
                    { found = true; }
                }
            assertTrue(found, "no SESSION location of the env-var storage in "+net.getSourceLocations());
            }
        }

    @Test
    void envVarOverridesAreReadInARealFactory()
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create(COMPANY, APP).build())
            {
            Configuration net = factory.getConfig("network");
            // DEMOAPP_NETWORK_SERVER_HOST
            assertEquals("0.0.0.0", net.getString("server/host"));
            // DEMOAPP_NETWORK_MAX__CONNECTIONS: a literal '_' in the key is written doubled
            assertEquals(42, net.getInteger("max_connections"));
            }
        }

    /** within SESSION: env vars override SESSION files; keys only in the file stay visible. */
    @Test
    void envVarsWinOverSessionFiles()
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create(COMPANY, APP).build())
            {
            Configuration net = factory.getConfig("network");
            assertEquals("only-in-file", net.getString("server/name"), "the SESSION file was not read; the test setup is broken");
            assertEquals("0.0.0.0", net.getString("server/host"));
            }
        }

    /**
     * within SESSION: a value put by code overrides env vars. The key is set by an env var and absent from the
     * SESSION file, so the write goes to the in-memory SESSION layer, which ranks above both.
     * (A key that already exists in a writable SESSION file is updated there, in place; the env var then still wins.)
     */
    @Test
    void codeWinsOverEnvVars()
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create(COMPANY, APP).build())
            {
            Configuration net = factory.getConfig("network");
            net.put("max_connections", 7, ConfigScope.SESSION);
            assertEquals(7, net.getInteger("max_connections"));
            }
        // the value stays in memory: the SESSION file below the working directory is not written
        assertFalse(readSessionFile().contains("max_connections"), "put(…, SESSION) wrote a new key into the SESSION file");
        }

    private static String readSessionFile()
        {
        try
            { return new String(Files.readAllBytes(sessionFile), StandardCharsets.UTF_8); }
        catch (IOException e)
            { throw new UncheckedIOException(e); }
        }

    /** test mode: the environment belongs to the test environment (CI job, container), so it is read. */
    @Test
    void envVarsAreReadInTestMode()
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create(COMPANY, APP).setTestMode(true).build())
            {
            assertEquals("0.0.0.0", factory.getConfig("network").getString("server/host"));
            }
        }

    /** test mode: setTestEnvironment() wins per name over the real environment; other real variables stay. */
    @Test
    void testEnvironmentOverlaysRealOne()
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create(COMPANY, APP)
                .setTestMode(true)
                .setTestEnvironment(Collections.singletonMap("DEMOAPP_NETWORK_SERVER_HOST", "from-test-env"))
                .build())
            {
            Configuration net = factory.getConfig("network");
            assertEquals("from-test-env", net.getString("server/host"));
            assertEquals(42, net.getInteger("max_connections"));
            }
        }

    /** test mode with the real environment left out in code: only setTestEnvironment() is read. */
    @Test
    void realEnvironmentLeftOutInCode()
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create(COMPANY, APP)
                .setFeature(EnvVarFeatures.REAL_ENVIRONMENT_IN_TEST_MODE, false)
                .setTestMode(true)
                .setTestEnvironment(Collections.singletonMap("DEMOAPP_NETWORK_SERVER_HOST", "from-test-env"))
                .build())
            {
            Configuration net = factory.getConfig("network");
            assertEquals("from-test-env", net.getString("server/host"));
            assertThrows(ConfigException.class, ()->net.getInteger("max_connections"), "the real variable was read");
            }
        }

    /** outside test mode, setTestEnvironment() is ignored. */
    @Test
    void testEnvironmentIgnoredOutsideTestMode()
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create(COMPANY, APP)
                .setTestEnvironment(Collections.singletonMap("DEMOAPP_NETWORK_SERVER_HOST", "from-test-env"))
                .build())
            {
            assertEquals("0.0.0.0", factory.getConfig("network").getString("server/host"));
            }
        }

    /**
     * test mode with ENVVAR_REAL_ENVIRONMENT_IN_TEST_MODE=false in the component's mconfig.properties
     * (src/test/resources/.config/ACME/envOptOutApp/); surefire sets ENVOPTOUTAPP_NETWORK_SERVER_HOST.
     * Needs module features registered before self-configuration (feature SPI, MLIB-164).
     */
    @Test
    void realEnvironmentLeftOutInComponentFile()
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create(COMPANY, "envOptOutApp").setTestMode(true).build())
            {
            assertFalse(hasEnvVarLocation(factory.getConfig("network")));
            }
        }

    private static boolean hasEnvVarLocation(Configuration cfg)
        {
        for (ConfigLocation location : cfg.getSourceLocations())
            {
            if ("envvar".equals(((ConfigStorageLocation) location).getStorage().getProviderID()))
                { return true; }
            }
        return false;
        }
}
//___EOF___
