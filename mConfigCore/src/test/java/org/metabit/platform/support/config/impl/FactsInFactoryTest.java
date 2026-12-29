package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigFactoryHook;
import org.metabit.platform.support.config.interfaces.ConfigFactsPublisher;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.FactorySettings;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-158: facts through a real factory. Code ({@code setFact}, the fact-like features), the component file
 * ({@code facts/<key>}), a module publishing through its context, the freeze at the end of {@code build()}.
 */
class FactsInFactoryTest
{
    private static final String MODULE_ID = "facts-test-module";

    @Test
    void codeAssertsFactsThatTheFactoryShows() throws Exception
        {
        DefaultConfigFactoryBuilder b = builder("factsCodeApp");
        assertSame(b, b.setFact(ConfigFactKey.ROLE, "Frontend"), "chains");
        b.setFact(ConfigFactKey.HOST, "web01.example.com", ConfigFact.Stability.EPHEMERAL);
        try (ConfigFactory factory = b.build())
            {
            ConfigFact role = factory.getFacts().get(ConfigFactKey.ROLE).get();
            assertEquals("Frontend", role.getDisplayValue());
            assertEquals(Collections.singletonList("frontend"), role.getKeyForms());
            assertEquals(ConfigFact.Level.EXPLICIT, role.getLevel());
            assertEquals(ConfigFact.Stability.STABLE, role.getStability());
            assertEquals("code", role.getPublisherID());
            ConfigFact host = factory.getFacts().get(ConfigFactKey.HOST).get();
            assertEquals(Arrays.asList("web01.example.com", "web01"), host.getKeyForms());
            assertEquals(ConfigFact.Stability.EPHEMERAL, host.getStability());
            assertEquals("web01.example.com", settings(factory).getString(ConfigFeature.HOSTNAME), "the feature reads the fact");
            assertTrue(factory.getFacts().get(ConfigFactKey.OS).isPresent(), "detected");
            assertTrue(factory.getFacts().get(ConfigFactKey.OS).get().getKeyForms().isEmpty(), "os keys nothing");
            }
        }

    @Test
    void hostNameFeatureSetInCodeAssertsTheHost() throws Exception
        {
        DefaultConfigFactoryBuilder b = builder("factsFeatureApp");
        b.setFeature(ConfigFeature.HOSTNAME, "Box-7.Example.org");
        try (ConfigFactory factory = b.build())
            {
            ConfigFact host = factory.getFacts().get(ConfigFactKey.HOST).get();
            assertEquals(ConfigFact.Level.EXPLICIT, host.getLevel());
            assertEquals(ConfigFact.Stability.STABLE, host.getStability());
            assertEquals("feature HOSTNAME", host.getPublisherID());
            assertEquals(Arrays.asList("box-7.example.org", "box-7"), host.getKeyForms());
            }
        }

    @Test
    void setFactWinsOverTheHostNameFeature() throws Exception
        {
        DefaultConfigFactoryBuilder b = builder("factsBothApp");
        b.setFeature(ConfigFeature.HOSTNAME, "from-feature");
        b.setFact(ConfigFactKey.HOST, "from-fact");
        try (ConfigFactory factory = b.build())
            {
            ConfigFact host = factory.getFacts().get(ConfigFactKey.HOST).get();
            assertEquals("from-fact", host.getDisplayValue());
            assertFalse(host.isConflicted(), "the feature is not published when setFact asserted the host");
            }
        }

    @Test
    void storageFactBeatsDetectionAndIsFinalBeforeHooksRun() throws Exception
        {
        KeyedLocationTest.FakeStorage storage = new KeyedLocationTest.FakeStorage("facts-fake");
        storage.moduleID = MODULE_ID;
        storage.publishHost = "pod-7f9c";
        AtomicReference<String> seenByHook = new AtomicReference<>();
        DefaultConfigFactoryBuilder b = builder("factsModuleApp");
        b.additionalModulesForTest.add(()->ConfigModuleDescriptor.builder(MODULE_ID)
                .fact(ConfigFactKey.HOST)
                .storage("facts-fake", org.metabit.platform.support.config.interfaces.StorageCategory.LOCAL, ()->storage)
                .factoryHook("facts-hook", ()->new LatePublishingHook(seenByHook))
                .build());
        try (ConfigFactory factory = b.build())
            {
            ConfigFact host = factory.getFacts().get(ConfigFactKey.HOST).get();
            assertEquals("pod-7f9c", host.getDisplayValue());
            assertEquals(ConfigFact.Level.CLOUD, host.getLevel());
            assertEquals(ConfigFact.Stability.EPHEMERAL, host.getStability());
            assertEquals(MODULE_ID, host.getPublisherID());
            assertEquals("pod-7f9c", settings(factory).getString(ConfigFeature.HOSTNAME), "the feature follows the fact");
            assertEquals("final, refused", seenByHook.get(), "facts are final before hooks get the factory");
            }
        }

    @Test
    void componentFileAssertsFactsButNotTheHost(@TempDir Path tmp) throws Exception
        {
        Path log = tmp.resolve("log.txt");
        String file = "facts/role=Billing\nfacts/environment=prod\nfacts/host=same-everywhere\nfacts/nosuch=x\nHOSTNAME=also-refused\n";
        try (ConfigFactory factory = buildWithComponentFile(tmp, file, null, log))
            {
            ConfigFacts facts = factory.getFacts();
            assertEquals("Billing", facts.get(ConfigFactKey.ROLE).get().getDisplayValue());
            assertEquals("component-file", facts.get(ConfigFactKey.ROLE).get().getPublisherID());
            assertEquals(Collections.singletonList("prod"), facts.get(ConfigFactKey.ENVIRONMENT).get().getKeyForms());
            ConfigFact host = facts.get(ConfigFactKey.HOST).orElse(null);
            assertTrue((host == null) || (host.getLevel() == ConfigFact.Level.DETECTED), "host not taken from the file");
            }
        String text = new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
        assertTrue(text.contains("ignoring fact host"), text);
        assertTrue(text.contains("unknown fact nosuch"), text);
        assertTrue(text.contains("ignoring HOSTNAME"), text);
        }

    @Test
    void codeWinsOverTheComponentFile(@TempDir Path tmp) throws Exception
        {
        try (ConfigFactory factory = buildWithComponentFile(tmp, "facts/role=from-file\n", "from-code", tmp.resolve("log.txt")))
            {
            ConfigFact role = factory.getFacts().get(ConfigFactKey.ROLE).get();
            assertEquals("from-code", role.getDisplayValue());
            assertFalse(role.isConflicted());
            }
        }

    @Test
    void aBuilderBuildsSeveralFactoriesWithFactsOfTheirOwn() throws Exception
        {
        DefaultConfigFactoryBuilder b = builder("factsTwiceApp");
        b.setFact(ConfigFactKey.ROLE, "web");
        b.setFeature(ConfigFeature.HOSTNAME, "box");
        try (ConfigFactory first = b.build(); ConfigFactory second = b.build())
            {
            assertNotSame(first.getFacts(), second.getFacts());
            assertEquals("web", second.getFacts().get(ConfigFactKey.ROLE).get().getDisplayValue());
            assertFalse(second.getFacts().get(ConfigFactKey.HOST).get().isConflicted());
            }
        }

    @Test
    void descriptorChecksFactKeys()
        {
        ConfigFactKeyInterface own = key("acme.rack");
        assertEquals(Arrays.asList(ConfigFactKey.TENANT, own),
                ConfigModuleDescriptor.builder("m").fact(ConfigFactKey.TENANT).fact(own).fact(ConfigFactKey.TENANT).build().getFactKeys());
        assertThrows(IllegalArgumentException.class, ()->ConfigModuleDescriptor.builder("m").fact(key("rack")), "own keys need a prefix");
        assertThrows(IllegalArgumentException.class, ()->ConfigModuleDescriptor.builder("m").fact(key("host")), "core name reused");
        assertThrows(IllegalArgumentException.class, ()->ConfigModuleDescriptor.builder("m").fact(key("Acme.Rack")), "lower case only");
        assertThrows(IllegalArgumentException.class, ()->ConfigModuleDescriptor.builder("m").fact(null));
        }

    // ---- helpers ----------------------------------------------------------------------------------------------------

    /** tries to publish when the factory initialises it: too late, the storages have started. */
    private static final class LatePublishingHook implements ConfigFactoryHook
    {
        private final AtomicReference<String> seen;

        LatePublishingHook(AtomicReference<String> seen) { this.seen = seen; }

        @Override public String getHookID() { return "facts-hook"; }

        @Override
        public boolean initialize(ConfigFactoryContext ctx)
            {
            ConfigFactsPublisher p = ctx.getFactsPublisher(MODULE_ID);
            String state = p.isFinal(ConfigFactKey.HOST) ? "final" : "open";
            try
                {
                p.publish(ConfigFactKey.HOST, "late", ConfigFact.Level.CLOUD, ConfigFact.Stability.EPHEMERAL);
                seen.set(state+", accepted");
                }
            catch (IllegalStateException e)
                { seen.set(state+", refused"); }
            return true;
            }
    }

    private static ConfigFactKeyInterface key(String name)
        {
        return new ConfigFactKeyInterface()
            {
            @Override public String getKey() { return name; }
            @Override public ConfigScope getKeyedScope() { return ConfigScope.HOST; }
            };
        }

    private static DefaultConfigFactoryBuilder builder(String app)
        {
        DefaultConfigFactoryBuilder b = new DefaultConfigFactoryBuilder("ACME", app);
        b.setTestMode(true);
        return b;
        }

    private static FactorySettings settings(ConfigFactory factory)
        {
        return ConfigFactoryDiagnostics.settingsOf(factory);
        }

    /** builds a factory whose class path has a component file with the given content. */
    private static ConfigFactory buildWithComponentFile(Path tmp, String componentFile, String codeRole, Path log) throws Exception
        {
        Path dir = tmp.resolve("cp/.config/ACME/factsFileApp");
        Files.createDirectories(dir);
        Files.write(dir.resolve("mconfig.properties"), componentFile.getBytes(StandardCharsets.ISO_8859_1));
        Thread thread = Thread.currentThread();
        ClassLoader saved = thread.getContextClassLoader();
        try (URLClassLoader cl = new URLClassLoader(new URL[]{tmp.resolve("cp").toUri().toURL()}, FactsInFactoryTest.class.getClassLoader()))
            {
            thread.setContextClassLoader(cl);
            DefaultConfigFactoryBuilder b = builder("factsFileApp");
            b.setFeature(ConfigFeature.USE_CONTEXT_CLASS_LOADER, true);
            b.setFeature(ConfigFeature.LOGGING_REDIRECT_TARGET, "file:"+log);
            if (codeRole != null)
                { b.setFact(ConfigFactKey.ROLE, codeRole); }
            return b.build();
            }
        finally
            {
            thread.setContextClassLoader(saved);
            }
        }
}
//___EOF___
