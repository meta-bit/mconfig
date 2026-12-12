package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigEvent;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.SourceSpec;
import org.metabit.platform.support.config.StorageInstanceSpec;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigSecretsAdapter;
import org.metabit.platform.support.config.interfaces.ConfigSecretsProvider;
import org.metabit.platform.support.config.interfaces.StorageCategory;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * MLIB-152 / MLIB-170, cut line 2 (2026-12-03): core turns secrets providers into storage providers through the secrets
 * adapter, and refuses them without one.
 */
class SecretsAdapterWiringTest
{
    private static final String ID = "sw-test";

    private final List<String>          log      = new ArrayList<>();
    private final List<StorageCategory> adapted  = new ArrayList<>();
    private final ConfigSecretsProvider provider = secretsProvider(ID);

    private static ConfigSecretsProvider secretsProvider(String id)
        {
        ConfigSecretsProvider p = mock(ConfigSecretsProvider.class);
        when(p.getProviderID()).thenReturn(id);
        return p;
        }

    /* the adapter of mConfigSecrets, replaced by one returning a recording storage provider */
    private final ConfigSecretsAdapter adapter = (p, category)->
        {
        adapted.add(category);
        return new RecordingProvider(p.getProviderID(), log);
        };

    private DefaultConfigFactoryBuilder builder(boolean withAdapter)
        {
        DefaultConfigFactoryBuilder b = new DefaultConfigFactoryBuilder("ACME", "secretsWiringApp");
        b.setTestMode(true);
        b.additionalModulesForTest.add(()->ConfigModuleDescriptor.builder("sw-provider-module")
                .secretsProvider(ID, StorageCategory.SECRET_STORE_LOCAL, ()->provider)
                .build());
        if (withAdapter)
            {
            b.additionalModulesForTest.add(()->ConfigModuleDescriptor.builder("sw-adapter-module")
                    .secretsAdapter("sw-adapter", ()->adapter)
                    .build());
            }
        return b;
        }

    private static ConfigEvent event(ConfigFactory factory, String detailCode, String contribution)
        {
        for (ConfigEvent e : factory.getEvents())
            {
            if (detailCode.equals(e.getDetailCode()) && contribution.equals(e.getAttributes().get("contribution")))
                { return e; }
            }
        return null;
        }

    @Test
    void withoutTheAdapterTheProviderIsRefusedWithAClearMessage()
        {
        try (ConfigFactory factory = builder(false).build())
            {
            ConfigEvent e = event(factory, DefaultConfigFactoryBuilder.SECRETS_ADAPTER_MISSING, ID);
            assertNotNull(e, "a SOURCE_UNAVAILABLE event for the provider");
            assertEquals(ConfigEvent.Kind.SOURCE_UNAVAILABLE, e.getKind());
            assertTrue(e.getMessage().contains("mconfigsecrets"), e.getMessage());
            assertTrue(log.isEmpty(), "nothing of it runs: "+log);
            }
        }

    @Test
    void withTheAdapterItsInstancesRunLikeStorages()
        {
        DefaultConfigFactoryBuilder b = builder(true);
        b.addSource(SourceSpec.of(ConfigScope.USER, StorageInstanceSpec.builder(ID).name("one").build(), null));
        try (ConfigFactory factory = b.build())
            {
            assertEquals(List.of(StorageCategory.SECRET_STORE_LOCAL), adapted, "adapted once, with the declared category");
            assertTrue(log.stream().anyMatch(s->s.startsWith("create ") && s.contains("one")), log.toString());
            assertTrue(log.stream().anyMatch(s->s.startsWith("postInit ")), log.toString());
            assertNull(event(factory, DefaultConfigFactoryBuilder.SECRETS_ADAPTER_MISSING, ID));
            }
        assertTrue(log.stream().anyMatch(s->s.startsWith("close ")), "closed with the factory: "+log);
        }

    @Test
    void aSecretsProviderWithAStorageIDIsRefused()
        {
        DefaultConfigFactoryBuilder b = builder(true);
        b.additionalModulesForTest.add(()->ConfigModuleDescriptor.builder("sw-clash-module")
                .storage("sw-clash", StorageCategory.SHARED, ()->new RecordingProvider("sw-clash", new ArrayList<>()))
                .secretsProvider("sw-clash", StorageCategory.SECRET_STORE_LOCAL, ()->secretsProvider("sw-clash"))
                .build());
        try (ConfigFactory factory = b.build())
            {
            ConfigEvent e = event(factory, ContributionLoader.DETAIL_CODE, "sw-clash");
            assertNotNull(e, "refused like two storages with one ID");
            assertEquals(1, adapted.size(), "only the provider without a clash was adapted");
            }
        }
}
//___EOF___
