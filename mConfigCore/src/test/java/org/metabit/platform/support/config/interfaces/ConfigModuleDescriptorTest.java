package org.metabit.platform.support.config.interfaces;

import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigFeatureBase;
import org.metabit.platform.support.config.ConfigFeatureInterface;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** descriptor syntax rules and immutability (MLIB-168). */
class ConfigModuleDescriptorTest
{
    private static final ConfigFeatureInterface F1 = new ConfigFeatureBase("DESCTEST_ONE", ConfigFeature.ValueType.STRING, "x");
    private static final ConfigFeatureInterface F2 = new ConfigFeatureBase("DESCTEST_TWO", ConfigFeature.ValueType.BOOLEAN, false);

    @Test
    void moduleIdFollowsTheIdPattern()
        {
        assertDoesNotThrow(()->ConfigModuleDescriptor.builder("kubernetes-fabric8_2"));
        assertThrows(IllegalArgumentException.class, ()->ConfigModuleDescriptor.builder(null));
        assertThrows(IllegalArgumentException.class, ()->ConfigModuleDescriptor.builder(""));
        assertThrows(IllegalArgumentException.class, ()->ConfigModuleDescriptor.builder("vault.v2"));
        assertThrows(IllegalArgumentException.class, ()->ConfigModuleDescriptor.builder("a b"));
        assertThrows(IllegalArgumentException.class, ()->ConfigModuleDescriptor.builder("x\ny"));
        }

    @Test
    void prefixIsUpperCaseAndEndsInUnderscore()
        {
        assertDoesNotThrow(()->new ConfigModuleDescriptor.Capability("aws-secrets", "AWS_SECRETS_"));
        assertDoesNotThrow(()->new ConfigModuleDescriptor.Capability("k8s", "K8S_"));
        assertThrows(IllegalArgumentException.class, ()->new ConfigModuleDescriptor.Capability("vault", "VAULT"));
        assertThrows(IllegalArgumentException.class, ()->new ConfigModuleDescriptor.Capability("vault", "vault_"));
        assertThrows(IllegalArgumentException.class, ()->new ConfigModuleDescriptor.Capability("vault", "_"));
        assertThrows(IllegalArgumentException.class, ()->new ConfigModuleDescriptor.Capability("vault", "VAULT__"));
        assertThrows(IllegalArgumentException.class, ()->new ConfigModuleDescriptor.Capability("vault", null));
        assertThrows(IllegalArgumentException.class, ()->new ConfigModuleDescriptor.Capability("a/b", "AB_"));
        }

    @Test
    void featureAndAliasNamesAreChecked()
        {
        ConfigModuleDescriptor.Builder b = ConfigModuleDescriptor.builder("desctest");
        assertThrows(IllegalArgumentException.class, ()->b.feature(null));
        assertThrows(IllegalArgumentException.class, ()->b.feature(new ConfigFeatureBase("desctest_lower", ConfigFeature.ValueType.STRING)));
        assertThrows(IllegalArgumentException.class, ()->b.deprecatedAlias("old name", F1));
        assertThrows(IllegalArgumentException.class, ()->b.deprecatedAlias("OLD", null));
        }

    @Test
    void aliasMustPointToADeclaredFeature()
        {
        assertThrows(IllegalArgumentException.class, ()->ConfigModuleDescriptor.builder("desctest")
                .capability("desctest", "DESCTEST_").feature(F1).deprecatedAlias("OLD_TWO", F2).build());
        assertThrows(IllegalArgumentException.class, ()->ConfigModuleDescriptor.builder("desctest")
                .capability("desctest", "DESCTEST_").feature(F1).deprecatedAlias("DESCTEST_ONE", F1).build());
        ConfigModuleDescriptor d = ConfigModuleDescriptor.builder("desctest")
                .capability("desctest", "DESCTEST_").feature(F1).deprecatedAlias("OLD_ONE", F1).build();
        assertSame(F1, d.getDeprecatedAliases().get("OLD_ONE"));
        }

    @Test
    void descriptorIsImmutableAndDoesNotFollowTheBuilder()
        {
        ConfigModuleDescriptor.Builder b = ConfigModuleDescriptor.builder("desctest")
                .capability("desctest", "DESCTEST_").feature(F1).storage("desctest", StorageCategory.LOCAL, ()->null).format("DESCFMT", ()->null);
        ConfigModuleDescriptor d = b.build();
        b.feature(F2).storage("other", StorageCategory.LOCAL, ()->null).format("OTHERFMT", ()->null).capability("x", "X_");

        assertEquals(1, d.getFeatures().size());
        assertEquals(1, d.getStorageIDs().size());
        assertEquals(1, d.getFormatIDs().size());
        assertEquals(1, d.getCapabilities().size());
        assertThrows(UnsupportedOperationException.class, ()->d.getFeatures().add(F2));
        assertThrows(UnsupportedOperationException.class, ()->d.getStorageIDs().add("x"));
        assertThrows(UnsupportedOperationException.class, ()->d.getContributions().clear());
        assertThrows(UnsupportedOperationException.class, ()->d.getCapabilities().clear());
        assertThrows(UnsupportedOperationException.class, ()->d.getDeprecatedAliases().put("A", F1));
        }

    @Test
    void duplicatesAreKeptOnceAndToStringNamesTheParts()
        {
        ConfigModuleDescriptor d = ConfigModuleDescriptor.builder("desctest")
                .capability("desctest", "DESCTEST_").capability("desctest", "DESCTEST_")
                .feature(F1).feature(F1).storage("s", StorageCategory.SHARED, ()->null).build();
        assertEquals(1, d.getCapabilities().size());
        assertEquals(1, d.getFeatures().size());
        assertEquals(1, d.getStorageIDs().size());
        String s = d.toString();
        assertTrue(s.contains("desctest") && s.contains("DESCTEST_ONE") && s.contains("DESCTEST_") && s.contains("storage s (SHARED)"), s);
        }

    /** MLIB-169: contributions carry kind, ID, supplier, and for storages a required category. */
    @Test
    void contributionsAreCheckedAndKeptByKind()
        {
        ConfigModuleDescriptor.Builder b = ConfigModuleDescriptor.builder("desctest");
        assertThrows(IllegalArgumentException.class, ()->b.storage("s", null, ()->null), "a storage needs a category");
        assertThrows(IllegalArgumentException.class, ()->b.storage("s", StorageCategory.LOCAL, null), "a contribution needs a supplier");
        assertThrows(IllegalArgumentException.class, ()->b.format("bad.id", ()->null), "IDs follow the ID pattern");
        assertThrows(IllegalArgumentException.class, ()->b.logger(null, ()->null));

        b.storage("same", StorageCategory.LOCAL, ()->null).format("same", ()->null).logger("log", ()->null);
        assertThrows(IllegalArgumentException.class, ()->b.storage("same", StorageCategory.BUNDLED, ()->null),
                "the same ID twice for one kind in one module");

        ConfigModuleDescriptor d = b.build();
        assertEquals(3, d.getContributions().size());
        assertEquals(1, d.getContributions(ConfigModuleDescriptor.ContributionKind.FORMAT).size());
        ConfigModuleDescriptor.Contribution<?> storage = d.getContributions(ConfigModuleDescriptor.ContributionKind.STORAGE).get(0);
        assertEquals("same", storage.getId());
        assertEquals(StorageCategory.LOCAL, storage.getCategory());
        assertNull(d.getContributions(ConfigModuleDescriptor.ContributionKind.LOGGER).get(0).getCategory());
        }

    @Test
    void bootstrapConfigNeedsADeclaredStringFeatureAndAnAbsoluteResource()
        {
        String res = "/META-INF/mconfig/desctest.mconfig-schema.json";
        ConfigModuleDescriptor d = ConfigModuleDescriptor.builder("desctest")
                .capability("desctest", "DESCTEST_").feature(F1).bootstrapConfig(F1, res).build();
        assertEquals(1, d.getBootstrapConfigs().size());
        assertSame(F1, d.getBootstrapConfigs().get(0).getNameFeature());
        assertEquals(res, d.getBootstrapConfigs().get(0).getSchemaResource());
        assertThrows(UnsupportedOperationException.class, ()->d.getBootstrapConfigs().clear());
        // undeclared, or not a STRING
        assertThrows(IllegalArgumentException.class, ()->ConfigModuleDescriptor.builder("desctest")
                .capability("desctest", "DESCTEST_").feature(F2).bootstrapConfig(F1, res).build());
        assertThrows(IllegalArgumentException.class, ()->ConfigModuleDescriptor.builder("desctest")
                .capability("desctest", "DESCTEST_").feature(F2).bootstrapConfig(F2, res).build());
        ConfigModuleDescriptor.Builder b = ConfigModuleDescriptor.builder("desctest").capability("desctest", "DESCTEST_").feature(F1);
        assertThrows(IllegalArgumentException.class, ()->b.bootstrapConfig(null, res));
        assertThrows(IllegalArgumentException.class, ()->b.bootstrapConfig(F1, null));
        assertThrows(IllegalArgumentException.class, ()->b.bootstrapConfig(F1, "META-INF/mconfig/x.json"), "relative");
        assertThrows(IllegalArgumentException.class, ()->b.bootstrapConfig(F1, "/META-INF/../x.json"));
        b.bootstrapConfig(F1, res);
        assertThrows(IllegalArgumentException.class, ()->b.bootstrapConfig(F1, res), "declared twice");
        }
}
//___EOF___
