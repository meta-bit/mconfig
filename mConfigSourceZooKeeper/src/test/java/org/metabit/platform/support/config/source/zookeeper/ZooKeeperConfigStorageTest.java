/*
 * Copyright 2018-2026 metabit GmbH
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.metabit.platform.support.config.source.zookeeper;

import org.apache.curator.framework.CuratorFramework;
import org.apache.curator.framework.CuratorFrameworkFactory;
import org.apache.curator.retry.ExponentialBackoffRetry;
import org.apache.curator.test.TestingServer;
import org.junit.jupiter.api.*;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.Configuration;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

public class ZooKeeperConfigStorageTest
{
    private TestingServer zkServer;
    private CuratorFramework client;

    @BeforeEach
    void setUp() throws Exception
    {
        zkServer = new TestingServer();
        zkServer.start();

        client = CuratorFrameworkFactory.newClient(zkServer.getConnectString(), new ExponentialBackoffRetry(1000, 3));
        client.start();

        // Prepare test data in ZK
        String content = "{\n  \"app\": {\n    \"name\": \"ZKTestApp\",\n    \"version\": \"1.0\"\n  }\n}";
        client.create().creatingParentsIfNeeded().forPath("/mconfig-test/cluster/test-config", content.getBytes(StandardCharsets.UTF_8));
    }

    @AfterEach
    void tearDown() throws Exception
    {
        if (client != null) client.close();
        if (zkServer != null) zkServer.stop();
    }

    @Test
    void testZooKeeperSource() throws Exception
    {
        // Create a temporary zookeeper.json in a SCOPED directory
        Path tempBaseDir = Files.createTempDirectory("mconfig-zk-test");
        Path userConfigDir = tempBaseDir.resolve("USER");
        Files.createDirectories(userConfigDir);
        
        String zookeeperJson = "{\n" +
                "  \"connectString\": \"" + zkServer.getConnectString() + "\",\n" +
                "  \"rootPath\": \"/mconfig-test\"\n" +
                "}";
        Files.write(userConfigDir.resolve("zookeeper.json"), zookeeperJson.getBytes(StandardCharsets.UTF_8));

        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", "test-app");
        builder.setTestMode(true);
        builder.setFeature(ZooKeeperFeatures.BYPASS_TEST, true);
        builder.setFeature(ConfigFeature.EXCEPTION_WHEN_CONFIGURATION_NOT_FOUND, false);
        builder.setTestConfigPaths(ConfigScope.USER, java.util.Collections.singletonList(userConfigDir.toString()));
        
        try (ConfigFactory factory = builder.build())
        {
            Configuration config = factory.getConfig("test-config");
            assertNotNull(config);
            assertEquals("ZKTestApp", config.getString("app/name"));
            assertEquals("1.0", config.getString("app/version"));
        }
    }

    /** a znode name with a space: the entry URI is valid, characters quoted (URI.create threw on it up to 0.9.1) */
    @Test
    void entryUriOfAZnodeWithASpaceIsValid() throws Exception
    {
        client.create().creatingParentsIfNeeded().forPath("/mconfig space/cluster/test-config", "{\"app\": {\"name\": \"spaced\"}}".getBytes(StandardCharsets.UTF_8));
        Path userConfigDir = Files.createDirectories(Files.createTempDirectory("mconfig-zk-space").resolve("USER"));
        Files.write(userConfigDir.resolve("zookeeper.json"), ("{\"connectString\": \""+zkServer.getConnectString()+"\", \"rootPath\": \"/mconfig space\"}").getBytes(StandardCharsets.UTF_8));
        try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "test-app").setTestMode(true)
                .setFeature(ZooKeeperFeatures.BYPASS_TEST, true)
                .setTestConfigPaths(ConfigScope.USER, java.util.Collections.singletonList(userConfigDir.toString())).build())
        {
            Configuration config = factory.getConfig("test-config");
            assertEquals("spaced", config.getString("app/name"));
            java.net.URI uri = config.getConfigEntryFromFullKey("app/name", null).getURI();
            assertEquals("zookeeper", uri.getScheme());
            assertTrue(uri.getPath().startsWith("/mconfig space/"), uri.toString());
            assertTrue(uri.toString().contains("mconfig%20space"), uri.toString());
        }
    }

    @Test
    void testZooKeeperRetryConfig() throws Exception
    {
        // Create a temporary zookeeper.json with custom retry settings
        Path tempBaseDir = Files.createTempDirectory("mconfig-zk-retry-test");
        Path userConfigDir = tempBaseDir.resolve("USER");
        Files.createDirectories(userConfigDir);

        String zookeeperJson = "{\n" +
                "  \"connectString\": \"" + zkServer.getConnectString() + "\",\n" +
                "  \"rootPath\": \"/mconfig-test\",\n" +
                "  \"retryBaseSleepMs\": 500,\n" +
                "  \"retryMaxRetries\": 5\n" +
                "}";
        Files.write(userConfigDir.resolve("zookeeper.json"), zookeeperJson.getBytes(StandardCharsets.UTF_8));

        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", "test-app");
        builder.setTestMode(true);
        builder.setFeature(ZooKeeperFeatures.BYPASS_TEST, true);
        builder.setTestConfigPaths(ConfigScope.USER, java.util.Collections.singletonList(userConfigDir.toString()));

        try (ConfigFactory factory = builder.build())
        {
            Configuration config = factory.getConfig("test-config");
            assertNotNull(config);
            assertEquals("ZKTestApp", config.getString("app/name"));
        }
    }

    @Test
    void renamedBootstrapConfigurationWithSchemaDefaults() throws Exception
    {
        // only the connect string: root path, timeout and retries come from the module's bundled schema (MLIB-183)
        client.create().creatingParentsIfNeeded().forPath("/mconfig/cluster/default-root", "{\"from\": \"default root\"}".getBytes(StandardCharsets.UTF_8));
        Path userConfigDir = Files.createTempDirectory("mconfig-zk-renamed").resolve("USER");
        Files.createDirectories(userConfigDir);
        Files.write(userConfigDir.resolve("zk-cluster.json"), ("{\"connectString\": \"" + zkServer.getConnectString() + "\"}").getBytes(StandardCharsets.UTF_8));

        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", "test-app");
        builder.setTestMode(true);
        builder.setFeature(ZooKeeperFeatures.BYPASS_TEST, true);
        builder.setFeature(ZooKeeperFeatures.BOOTSTRAP_CONFIG_NAME, "zk-cluster");
        builder.setTestConfigPaths(ConfigScope.USER, java.util.Collections.singletonList(userConfigDir.toString()));

        try (ConfigFactory factory = builder.build())
        {
            assertEquals("default root", factory.getConfig("default-root").getString("from"), "rootPath default /mconfig");
            Configuration bootstrap = factory.getConfig("zk-cluster");
            assertEquals(60000, bootstrap.getInteger("sessionTimeoutMs"));
            assertEquals(3, bootstrap.getInteger("retryMaxRetries"));
        }
    }

    @Test
    void testZeroConfigStartup() throws Exception
    {
        // No zookeeper.json provided, no ZK features set.
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", "test-app");
        builder.setTestMode(true);
        // We ensure no test directories are set to simulate empty environment
        builder.setTestConfigPaths(org.metabit.platform.support.config.ConfigScope.USER, java.util.Collections.emptyList());

        try (ConfigFactory factory = builder.build())
        {
            // Factory should start fine
            assertNotNull(factory);
            
            // Getting a config should still work (it will just be empty or have JAR defaults)
            Configuration config = factory.getConfig("any-config");
            assertNotNull(config);
            assertTrue(config.isEmpty());
        }
    }

    /**
     * a node changed in ZooKeeper reaches a running configuration, and its subscribers are told once (MLIB-129;
     * this test was disabled, as nothing was read again before 0.9.1).
     */
    @Test
    void testZooKeeperUpdatePropagation() throws Exception
    {
        Path tempBaseDir = Files.createTempDirectory("mconfig-zk-update-test");
        Path userConfigDir = tempBaseDir.resolve("USER");
        Files.createDirectories(userConfigDir);

        String zookeeperJson = "{\n" +
                "  \"connectString\": \"" + zkServer.getConnectString() + "\",\n" +
                "  \"rootPath\": \"/mconfig-test\"\n" +
                "}";
        Files.write(userConfigDir.resolve("zookeeper.json"), zookeeperJson.getBytes(StandardCharsets.UTF_8));

        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", "test-app");
        builder.setTestMode(true);
        builder.setFeature(ZooKeeperFeatures.BYPASS_TEST, true);
        builder.setFeature(ConfigFeature.UPDATE_CHECK_FREQUENCY_MS, 100);
        builder.setTestConfigPaths(ConfigScope.USER, java.util.Collections.singletonList(userConfigDir.toString()));

        try (ConfigFactory factory = builder.build())
        {
            Configuration config = factory.getConfig("test-config");
            assertEquals("ZKTestApp", config.getString("app/name"));
            java.util.List<String> told = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
            config.subscribeToUpdates("app/name", loc -> told.add(config.getString("app/name")));
            Thread.sleep(500); // the cache's initial load is no change

            String newContent = "{\n  \"app\": {\n    \"name\": \"ZKTestAppUpdated\",\n    \"version\": \"1.1\"\n  }\n}";
            client.setData().forPath("/mconfig-test/cluster/test-config", newContent.getBytes(StandardCharsets.UTF_8));

            String seen = config.getString("app/name");
            long deadline = System.currentTimeMillis()+10_000;
            while (!"ZKTestAppUpdated".equals(seen) && System.currentTimeMillis() < deadline)
            {
                Thread.sleep(50);
                seen = config.getString("app/name");
            }
            assertEquals("ZKTestAppUpdated", seen, "the changed node arrives");
            Thread.sleep(500);
            assertEquals(java.util.List.of("ZKTestAppUpdated"), told, "told once, with the new value readable");
        }
    }

    // ---- nodes keyed by facts (MLIB-158) --------------------------------------------------------------------------

    /** the host's nodes (HOST) win over the cluster node; the full name wins over the short one; a role's node over /cluster. */
    @Test
    void hostAndRoleNodesAreReadByFact() throws Exception
    {
        node("/mconfig-test/hosts/web01/test-config", "{\"app\": {\"name\": \"from-short\", \"tier\": \"short\"}}");
        node("/mconfig-test/hosts/web01.example.com/test-config", "{\"app\": {\"tier\": \"full\"}}");
        node("/mconfig-test/hosts/other/test-config", "{\"app\": {\"owner\": \"someone else\"}}");
        node("/mconfig-test/roles/billing/test-config", "{\"app\": {\"version\": \"role\"}}");
        ConfigFactoryBuilder builder = keyedBuilder(null);
        builder.setFact(org.metabit.platform.support.config.ConfigFactKey.HOST, "Web01.Example.com");
        builder.setFact(org.metabit.platform.support.config.ConfigFactKey.ROLE, "billing");
        try (ConfigFactory factory = builder.build())
        {
            Configuration config = factory.getConfig("test-config");
            assertEquals("from-short", config.getString("app/name"), "HOST beats CLUSTER");
            assertEquals("full", config.getString("app/tier"), "the full name ranks above the short one");
            assertEquals("role", config.getString("app/version"), "the role's node beats /cluster");
            assertThrows(org.metabit.platform.support.config.ConfigException.class, () -> config.getString("app/owner"),
                    "another host's node is not read");
            assertTrue(bound(factory, "/hosts/web01.example.com").isWriteable(), "STABLE (setFact): writable");
            assertEquals(ConfigScope.HOST, bound(factory, "/hosts/web01").getScope());
            assertEquals(ConfigScope.CLUSTER, bound(factory, "/roles/billing").getScope());
        }
    }

    @Test
    void keyedNodesCanBeSwitchedOff() throws Exception
    {
        node("/mconfig-test/hosts/web01/test-config", "{\"app\": {\"name\": \"from-host\"}}");
        ConfigFactoryBuilder builder = keyedBuilder("\"keyedLocations\": false");
        builder.setFact(org.metabit.platform.support.config.ConfigFactKey.HOST, "web01");
        try (ConfigFactory factory = builder.build())
        {
            assertEquals("ZKTestApp", factory.getConfig("test-config").getString("app/name"));
            assertTrue(factory.getSearchList().stream().noneMatch(l -> l.toLocationString().contains("/hosts/")));
        }
    }

    @Test
    void detectedHostReadsButDoesNotWrite() throws Exception
    {
        try (ConfigFactory factory = keyedBuilder(null).build())
        {
            for (org.metabit.platform.support.config.ConfigLocation l : factory.getSearchList())
            {
                if (l.toLocationString().contains("/mconfig-test/hosts/"))
                    { assertFalse(l.isWriteable(), "UNKNOWN host, shared storage: read-only: "+l); }
            }
        }
    }

    private void node(String path, String json) throws Exception
    {
        client.create().creatingParentsIfNeeded().forPath(path, json.getBytes(StandardCharsets.UTF_8));
    }

    private ConfigFactoryBuilder keyedBuilder(String extraBootstrapSetting) throws Exception
    {
        Path userConfigDir = Files.createTempDirectory("mconfig-zk-keyed-test").resolve("USER");
        Files.createDirectories(userConfigDir);
        String zookeeperJson = "{\n  \"connectString\": \"" + zkServer.getConnectString() + "\",\n  \"rootPath\": \"/mconfig-test\""
                + ((extraBootstrapSetting != null) ? ",\n  " + extraBootstrapSetting : "") + "\n}";
        Files.write(userConfigDir.resolve("zookeeper.json"), zookeeperJson.getBytes(StandardCharsets.UTF_8));
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", "test-app");
        builder.setTestMode(true);
        builder.setFeature(ZooKeeperFeatures.BYPASS_TEST, true);
        builder.setTestConfigPaths(ConfigScope.USER, java.util.Collections.singletonList(userConfigDir.toString()));
        return builder;
    }

    private static org.metabit.platform.support.config.ConfigLocation bound(ConfigFactory factory, String suffix)
    {
        return factory.getSearchList().stream().filter(l -> l.toLocationString().endsWith(suffix)).findFirst()
                .orElseThrow(() -> new AssertionError("no location ending in " + suffix + ": " + factory.getSearchList()));
    }
}
