package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFact;
import org.metabit.platform.support.config.ConfigFactKey;
import org.metabit.platform.support.config.ConfigFactKeyInterface;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigFactsPublisher;

import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-158: the facts of a factory. Normalization (RFC 1123), precedence, same-level conflicts, the freeze, lazy
 * detection, and the rules for modules publishing.
 */
class ConfigFactsImplTest
{
    private static final ConfigFact.Level     EXPLICIT  = ConfigFact.Level.EXPLICIT;
    private static final ConfigFact.Level     CLOUD     = ConfigFact.Level.CLOUD;
    private static final ConfigFact.Stability STABLE    = ConfigFact.Stability.STABLE;
    private static final ConfigFact.Stability EPHEMERAL = ConfigFact.Stability.EPHEMERAL;

    /** a module's own key, as a module would define it */
    private static final ConfigFactKeyInterface ASG = new ConfigFactKeyInterface()
        {
        @Override public String getKey() { return "aws.asg-name"; }
        @Override public ConfigScope getKeyedScope() { return ConfigScope.CLUSTER; }
        };

    // ---- normalization (RFC 1123) -----------------------------------------------------------------------------------

    @Test
    void hostWithSeveralLabelsHasFullNameThenFirstLabel()
        {
        assertEquals(Arrays.asList("web01.example.com", "web01"), FactKeyForms.of(ConfigFactKey.HOST, " Web01.Example.COM\n"));
        assertEquals(Collections.singletonList("web01"), FactKeyForms.of(ConfigFactKey.HOST, "web01"), "one label: one form");
        }

    @Test
    void otherKeysHaveOneFormEvenWithDots()
        {
        assertEquals(Collections.singletonList("eu-west-1.prod"), FactKeyForms.of(ConfigFactKey.ROLE, "EU-West-1.prod"));
        }

    @Test
    void windowsUpperCaseNameIsLowered()
        {
        assertEquals(Collections.singletonList("desktop-4f2k9"), FactKeyForms.of(ConfigFactKey.HOST, "DESKTOP-4F2K9"));
        }

    @Test
    void valuesThatAreNoHostNamesHaveNoKeyForms()
        {
        String label63 = repeat('a', 63);
        String[] refused = {".", "..", "", " ", "a..b", ".a", "a.", "web01.example.com.", "-web", "web-", "we_b", "a/b", "a\\b", "ärger",
                            repeat('a', 64), label63+"."+label63+"."+label63+"."+label63};
        for (String value : refused)
            { assertTrue(FactKeyForms.of(ConfigFactKey.HOST, value).isEmpty(), "refused: "+value); }
        assertEquals(Collections.singletonList(label63), FactKeyForms.of(ConfigFactKey.HOST, label63), "63 is the label limit");
        String total253 = label63+"."+label63+"."+label63+"."+repeat('b', 61);
        assertEquals(253, total253.length());
        assertEquals(total253, FactKeyForms.of(ConfigFactKey.ROLE, total253).get(0), "253 is the total limit");
        }

    @Test
    void osKeysNothing()
        {
        assertTrue(FactKeyForms.of(ConfigFactKey.OS, "linux").isEmpty());
        }

    // ---- precedence, conflicts --------------------------------------------------------------------------------------

    @Test
    void explicitBeatsCloudBeatsDetected()
        {
        ConfigFactsImpl facts = withDetectedHost(()->"detected-box");
        assertEquals(ConfigFact.Level.DETECTED, facts.get(ConfigFactKey.HOST).get().getLevel());
        facts.publish(ConfigFactKey.HOST, "pod-7f9c", CLOUD, EPHEMERAL, "kubernetes");
        assertEquals("pod-7f9c", facts.get(ConfigFactKey.HOST).get().getDisplayValue());
        facts.publish(ConfigFactKey.HOST, "web01", EXPLICIT, STABLE, ConfigFactsImpl.PUBLISHER_CODE);
        facts.freeze();
        ConfigFact host = facts.get(ConfigFactKey.HOST).get();
        assertEquals("web01", host.getDisplayValue());
        assertEquals(EXPLICIT, host.getLevel());
        assertEquals(STABLE, host.getStability());
        assertEquals(ConfigFactsImpl.PUBLISHER_CODE, host.getPublisherID());
        assertFalse(host.isConflicted(), "different levels are no conflict");
        }

    @Test
    void detectionIsNeverRunWhenAHigherLevelPublished()
        {
        ConfigFactsImpl facts = withDetectedHost(()->fail("must not be called"));
        facts.publish(ConfigFactKey.HOST, "pod-1", CLOUD, EPHEMERAL, "kubernetes");
        facts.freeze();
        assertEquals("pod-1", facts.get(ConfigFactKey.HOST).get().getDisplayValue());
        assertTrue(facts.keys().contains(ConfigFactKey.HOST));
        }

    @Test
    void detectionRunsOnceAtFirstReadNotAtFreeze()
        {
        AtomicInteger calls = new AtomicInteger();
        ConfigFactsImpl facts = withDetectedHost(()->{ calls.incrementAndGet(); return "box-1.example.com"; });
        facts.freeze();
        assertEquals(0, calls.get(), "the freeze resolves no detection");
        ConfigFact host = facts.get("HOST").get();
        assertEquals(Arrays.asList("box-1.example.com", "box-1"), host.getKeyForms());
        assertEquals(ConfigFact.Stability.UNKNOWN, host.getStability(), "bare detection cannot tell");
        assertEquals(ConfigFactsImpl.PUBLISHER_CORE, host.getPublisherID());
        facts.get(ConfigFactKey.HOST);
        assertEquals(1, calls.get());
        }

    @Test
    void failingDetectionMeansNoFact()
        {
        ConfigFactsImpl facts = withDetectedHost(()->{ throw new SecurityException("no"); });
        facts.freeze();
        assertFalse(facts.get(ConfigFactKey.HOST).isPresent());
        assertFalse(facts.keys().contains(ConfigFactKey.HOST));
        }

    @Test
    void differentValuesAtTheSameLevelConflict()
        {
        ConfigFactsImpl facts = new ConfigFactsImpl();
        facts.publish(ConfigFactKey.ROLE, "frontend", CLOUD, STABLE, "kubernetes");
        facts.publish(ConfigFactKey.ROLE, "billing", CLOUD, STABLE, "aws");
        facts.freeze();
        ConfigFact role = facts.get(ConfigFactKey.ROLE).get();
        assertTrue(role.isConflicted());
        assertTrue(role.getKeyForms().isEmpty(), "a conflicted fact keys nothing");
        assertEquals("frontend", role.getDisplayValue(), "kept for diagnostics");
        assertEquals(Collections.singletonList("billing"), role.getConflictingValues());
        }

    @Test
    void sameValueInOtherCaseIsNoConflict()
        {
        ConfigFactsImpl facts = new ConfigFactsImpl();
        facts.publish(ConfigFactKey.ZONE, "eu-west-1a", CLOUD, STABLE, "aws");
        facts.publish(ConfigFactKey.ZONE, " EU-WEST-1A", CLOUD, STABLE, "other");
        facts.freeze();
        assertFalse(facts.get(ConfigFactKey.ZONE).get().isConflicted());
        }

    @Test
    void explicitResolvesALowerConflict()
        {
        ConfigFactsImpl facts = new ConfigFactsImpl();
        facts.publish(ConfigFactKey.ROLE, "frontend", CLOUD, STABLE, "kubernetes");
        facts.publish(ConfigFactKey.ROLE, "billing", CLOUD, STABLE, "aws");
        facts.publish(ConfigFactKey.ROLE, "billing", EXPLICIT, STABLE, ConfigFactsImpl.PUBLISHER_CODE);
        facts.freeze();
        ConfigFact role = facts.get(ConfigFactKey.ROLE).get();
        assertFalse(role.isConflicted());
        assertEquals(Collections.singletonList("billing"), role.getKeyForms());
        }

    @Test
    void invalidValueKeepsDisplayValueWithoutKeyForms()
        {
        ConfigFactsImpl facts = new ConfigFactsImpl();
        facts.publish(ConfigFactKey.TENANT, "ACME Corp", EXPLICIT, STABLE, ConfigFactsImpl.PUBLISHER_CODE);
        facts.freeze();
        ConfigFact tenant = facts.get(ConfigFactKey.TENANT).get();
        assertEquals("ACME Corp", tenant.getDisplayValue());
        assertTrue(tenant.getKeyForms().isEmpty());
        }

    // ---- freeze, publishing rules -----------------------------------------------------------------------------------

    @Test
    void publishingAfterTheFreezeFails()
        {
        ConfigFactsImpl facts = new ConfigFactsImpl();
        facts.declare("kubernetes", ConfigFactKey.TENANT);
        ConfigFactsPublisher publisher = facts.publisherFor("kubernetes");
        assertFalse(publisher.isFinal(ConfigFactKey.TENANT));
        facts.freeze();
        assertTrue(publisher.isFinal(ConfigFactKey.TENANT));
        assertThrows(IllegalStateException.class, ()->publisher.publish(ConfigFactKey.TENANT, "ns", CLOUD, STABLE));
        assertThrows(IllegalStateException.class, ()->facts.publish(ConfigFactKey.TENANT, "ns", EXPLICIT, STABLE, ConfigFactsImpl.PUBLISHER_CODE));
        }

    @Test
    void moduleMayPublishOnlyDeclaredKeysAndNotAsDetected()
        {
        ConfigFactsImpl facts = new ConfigFactsImpl();
        facts.declare("kubernetes", ConfigFactKey.TENANT);
        ConfigFactsPublisher publisher = facts.publisherFor("kubernetes");
        assertThrows(IllegalStateException.class, ()->publisher.publish(ConfigFactKey.ZONE, "z", CLOUD, STABLE), "not declared");
        assertThrows(IllegalStateException.class, ()->facts.publisherFor("aws").publish(ConfigFactKey.TENANT, "t", CLOUD, STABLE), "declared by another module");
        assertThrows(IllegalArgumentException.class, ()->publisher.publish(ConfigFactKey.TENANT, "t", ConfigFact.Level.DETECTED, STABLE));
        assertThrows(IllegalArgumentException.class, ()->publisher.publish(ConfigFactKey.TENANT, "  ", CLOUD, STABLE));
        assertThrows(IllegalArgumentException.class, ()->publisher.publish(ConfigFactKey.TENANT, "t", CLOUD, null));
        publisher.publish(ConfigFactKey.TENANT, "shop-prod", CLOUD, STABLE);
        facts.freeze();
        assertEquals("kubernetes", facts.get(ConfigFactKey.TENANT).get().getPublisherID());
        }

    @Test
    void moduleKeysBecomeKnownAndListed()
        {
        ConfigFactsImpl facts = new ConfigFactsImpl();
        assertFalse(facts.get("aws.asg-name").isPresent());
        facts.declare("aws", ASG);
        facts.publisherFor("aws").publish(ASG, "shop-asg", CLOUD, STABLE);
        facts.freeze();
        assertEquals(Collections.singletonList("shop-asg"), facts.get("aws.asg-name").get().getKeyForms());
        assertTrue(facts.keys().contains(ASG));
        }

    @Test
    void eachFactoryGetsFactsOfItsOwn()
        {
        ConfigFactsImpl code = new ConfigFactsImpl();
        code.publish(ConfigFactKey.ROLE, "web", EXPLICIT, STABLE, ConfigFactsImpl.PUBLISHER_CODE);
        ConfigFactsImpl detecting = withDetectedHost(()->"box");
        ConfigFactsImpl first = detecting.withSameDetection();
        first.adoptPublications(code);
        first.freeze();
        ConfigFactsImpl second = detecting.withSameDetection();
        second.adoptPublications(code);
        second.publish(ConfigFactKey.ZONE, "z1", CLOUD, STABLE, "aws"); // the first is frozen; the second is not
        second.freeze();
        assertEquals("web", first.get(ConfigFactKey.ROLE).get().getDisplayValue());
        assertEquals("box", first.get(ConfigFactKey.HOST).get().getDisplayValue());
        assertFalse(first.get(ConfigFactKey.ZONE).isPresent());
        assertEquals("z1", second.get(ConfigFactKey.ZONE).get().getDisplayValue());
        }

    // ---- helpers ----------------------------------------------------------------------------------------------------

    private static ConfigFactsImpl withDetectedHost(java.util.function.Supplier<String> supplier)
        {
        ConfigFactsImpl facts = new ConfigFactsImpl();
        facts.setDetection(ConfigFactKey.HOST, supplier, ConfigFact.Stability.UNKNOWN);
        return facts;
        }

    private static String repeat(char c, int n)
        {
        char[] a = new char[n];
        Arrays.fill(a, c);
        return new String(a);
        }
}
//___EOF___
