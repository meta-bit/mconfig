package org.metabit.testing.platform.support.config.test.agreement;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.metabit.platform.support.config.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * agreement test (MLIB-160): what a configuration lists ({@code getAllConfigurationKeysFlattened}) and what it reads
 * ({@code get}) must match, for every storage. Before 0.8.17 the environment-variable storage listed keys in a form
 * that could not be read back (5b3bc4ba); this checks the same for the other storages, with realistic content.
 * <p>
 * Each check: every listed key can be read, and every key the fixture contains is listed.
 */
class ListingAgreementTest
{
    private static final String COMPANY     = "agreement";
    private static final String APPLICATION = "listing";

    @TempDir
    Path dir;

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
            "properties | # comment\\nplain=hello\\nserver/host=example.org\\nserver/port=8443\\nwith.dot=dotted\\nempty=\\n"
                    + " | plain,server/host,server/port,with.dot,empty",
            // lists of scalars are entries (since 0.9.0); a list of maps and a null are neither listed nor readable
            "yaml | plain: hello\\nserver:\\n  host: example.org\\n  port: 8443\\nfeatures:\\n  - a\\n  - b\\nflow: [1, 2]\\n"
                    + "routes:\\n  - path: /a\\n  - path: /b\\nnothing: ~\\nwith.dot: dotted\\n"
                    + " | plain,server/host,server/port,features,flow,with.dot",
            "json | {\"plain\":\"hello\",\"server\":{\"host\":\"example.org\",\"port\":8443},\"features\":[\"a\",\"b\"],"
                    + "\"routes\":[{\"path\":\"/a\"}],\"nothing\":null,\"with.dot\":\"dotted\"}"
                    + " | plain,server/host,server/port,features,with.dot"})
    void filesListWhatTheyRead(String extension, String content, String expectedKeys) throws Exception
        {
        Files.write(dir.resolve("app." + extension), content.replace("\\n", "\n").getBytes(StandardCharsets.UTF_8));
        try (ConfigFactory factory = builder()
                .setTestConfigPaths(ConfigScope.USER, List.of(dir.toString()))
                .build())
            {
            assertAgreement(factory.getConfig("app"), EnumSet.of(ConfigScope.USER), expectedKeys.split(","));
            }
        }

    @Test
    void jarResourcesListWhatTheyRead() throws Exception
        {
        // src/test/resources/.config/agreement/listing/bundled.properties, read by the JAR storage at PRODUCT scope
        try (ConfigFactory factory = builder().build())
            {
            assertAgreement(factory.getConfig("bundled"), EnumSet.of(ConfigScope.PRODUCT),
                    "plain", "server/host", "server/port", "with.dot");
            }
        }

    @Test
    void environmentVariablesListWhatTheyRead() throws Exception
        {
        // <APP>_<CONFIG>_<KEY>: '/' as '_', a literal '_' as "__"
        Map<String, String> env = new HashMap<>();
        env.put("LISTING_APP_PLAIN", "hello");
        env.put("LISTING_APP_SERVER_HOST", "example.org");
        env.put("LISTING_APP_WITH__UNDERSCORE", "u");
        env.put("OTHER_APP_IGNORED", "x");
        try (ConfigFactory factory = builder().setTestEnvironment(env).build())
            {
            assertAgreement(factory.getConfig("app"), EnumSet.of(ConfigScope.SESSION),
                    "plain", "server/host", "with_underscore");
            }
        }

    @Test
    void runtimeValuesListWhatTheyRead() throws Exception
        {
        try (ConfigFactory factory = builder().build())
            {
            Configuration cfg = factory.getConfig("app");
            cfg.put("plain", "hello", ConfigScope.RUNTIME);
            cfg.put("server/host", "example.org", ConfigScope.RUNTIME);
            cfg.put("with.dot", "dotted", ConfigScope.RUNTIME);
            assertAgreement(cfg, EnumSet.of(ConfigScope.RUNTIME), "plain", "server/host", "with.dot");
            }
        }

    @Test
    void secretDirectoryListsWhatItReads() throws Exception
        {
        // one file per key, as a Kubernetes Secret volume mounts it: the kubelet's ..data link and dot entries are not keys
        Path secrets = Files.createDirectories(dir.resolve("secrets").resolve("app"));
        Path data = Files.createDirectories(secrets.resolve("..2026_12_05_10_00_00.000000001"));
        Files.write(data.resolve("db-password"), "s3cr3t".getBytes(StandardCharsets.UTF_8));
        Files.write(data.resolve("api.token"), "tok".getBytes(StandardCharsets.UTF_8));
        Files.createSymbolicLink(secrets.resolve("..data"), data.getFileName());
        Files.createSymbolicLink(secrets.resolve("db-password"), secrets.getFileSystem().getPath("..data", "db-password"));
        Files.createSymbolicLink(secrets.resolve("api.token"), secrets.getFileSystem().getPath("..data", "api.token"));
        Path config = Files.createDirectories(dir.resolve("boot"));
        Files.write(config.resolve("kubernetes.properties"), ("secretsDirs=" + dir.resolve("secrets").toString().replace("\\", "/") + "\n"
                + "configDirs=" + dir.resolve("no-config").toString().replace("\\", "/") + "\n"
                + "apiEndpoint=https://127.0.0.1:1\n").getBytes(StandardCharsets.UTF_8));
        try (ConfigFactory factory = builder()
                .setTestConfigPaths(ConfigScope.USER, List.of(config.toString()))
                .setFeature(ConfigFeature.DISABLED_MODULE_IDS, List.of(KubernetesModulesAgreementTest.FABRIC8_MODULE))
                .setFeature(org.metabit.platform.support.config.source.kubernetes.KubernetesFeatures.BYPASS_TEST, true)
                .build())
            {
            assertAgreement(factory.getConfig("app"), EnumSet.of(ConfigScope.SESSION), "db-password", "api.token");
            }
        }

    /** every listed key can be read; every expected key is listed. */
    static void assertAgreement(Configuration cfg, EnumSet<ConfigScope> scopes, String... expectedKeys) throws ConfigCheckedException
        {
        Set<String> listed = cfg.getAllConfigurationKeysFlattened(scopes);
        List<String> problems = new ArrayList<>();
        for (String key : listed)
            {
            ConfigEntry entry = cfg.getConfigEntryFromFullKey(key, scopes);
            if (entry == null)
                { problems.add("listed, not readable: " + key); }
            else if (entry.getValueAsBytes() == null)
                { problems.add("listed, readable, but no value: " + key); }
            }
        for (String key : expectedKeys)
            {
            String k = key.trim();
            if (!listed.contains(k))
                { problems.add("in the fixture, not listed: " + k + (cfg.getConfigEntryFromFullKey(k, scopes) != null ? " (readable)" : " (not readable either)")); }
            }
        assertTrue(problems.isEmpty(), problems + "; listed: " + listed);
        }

    private static ConfigFactoryBuilder builder() throws ConfigCheckedException
        {
        return ConfigFactoryBuilder.create(COMPANY, APPLICATION)
                .setTestMode(true)
                // both Kubernetes modules are on this class path; only one may be active (the secret mounts need one)
                .setFeature(ConfigFeature.DISABLED_MODULE_IDS, List.of(KubernetesModulesAgreementTest.FABRIC8_MODULE))
                .setFeature(ConfigFeature.EXCEPTION_ON_MISSING_ENTRY, false);
        }
}
//___EOF___
