package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.ConfigFeature;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * M2 (MLIB-138): STORAGE_TYPE_ALLOW_ALL_STORAGES=false restricts the storages to those covered by STORAGE_TYPE_PRIORITIES.
 */
class StorageAllowListTest
{
    @Test
    void entriesCoverIdAndPrefixedFamily()
        {
        List<String> list = Arrays.asList("files", "secrets");
        assertTrue(DefaultConfigFactoryBuilder.isStorageListed("files", list));
        assertTrue(DefaultConfigFactoryBuilder.isStorageListed("secrets.vault", list));
        assertFalse(DefaultConfigFactoryBuilder.isStorageListed("filesystem", list), "a plain prefix is not a family");
        assertFalse(DefaultConfigFactoryBuilder.isStorageListed("envvar", list));
        assertFalse(DefaultConfigFactoryBuilder.isStorageListed("envvar", null));
        }

    @Test
    void coreStoragesAreAlwaysAllowed()
        {
        List<String> none = Collections.emptyList();
        assertTrue(DefaultConfigFactoryBuilder.isStorageListed("defaults", none));
        assertTrue(DefaultConfigFactoryBuilder.isStorageListed("RAM-RUNTIME", none));
        assertTrue(DefaultConfigFactoryBuilder.isStorageListed("RAM-SESSION", none));
        }

    /** MLIB-164: the search-list sort ranks a storage by the same family matching as the allow list. */
    @Test
    void priorityIndexUsesFamilyMatching()
        {
        List<String> list = Arrays.asList("RAM", "secrets", "secrets.special", "envvar", "files");
        assertEquals(0, DefaultConfigFactoryBuilder.storagePriorityIndex("RAM-SESSION", list));
        assertEquals(1, DefaultConfigFactoryBuilder.storagePriorityIndex("secrets.vault", list));
        assertEquals(2, DefaultConfigFactoryBuilder.storagePriorityIndex("secrets.special", list), "an exact entry counts first");
        assertEquals(3, DefaultConfigFactoryBuilder.storagePriorityIndex("envvar", list));
        assertEquals(-1, DefaultConfigFactoryBuilder.storagePriorityIndex("filesystem", list), "a plain prefix is not a family");
        assertEquals(-1, DefaultConfigFactoryBuilder.storagePriorityIndex("files", null));
        }

    /** MLIB-164: by default, the in-memory SESSION layer ranks above SESSION files, so code wins and writes stay in memory. */
    @Test
    void defaultListPutsRamAboveFilesAndEnvBetween()
        {
        @SuppressWarnings("unchecked")
        List<String> defaults = (List<String>) ConfigFeature.STORAGE_TYPE_PRIORITIES.getDefaultValue();
        int ram = DefaultConfigFactoryBuilder.storagePriorityIndex("RAM-SESSION", defaults);
        int env = DefaultConfigFactoryBuilder.storagePriorityIndex("envvar", defaults);
        int files = DefaultConfigFactoryBuilder.storagePriorityIndex("files", defaults);
        assertTrue(ram >= 0 && ram < env && env < files, "RAM "+ram+", envvar "+env+", files "+files);
        }

    @Test
    void factoryKeepsOnlyListedStorages() throws Exception
        {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", "STORAGE_ALLOW_LIST_TEST")
                .setFeature(ConfigFeature.STORAGE_TYPE_ALLOW_ALL_STORAGES, false)
                .setFeature(ConfigFeature.STORAGE_TYPE_PRIORITIES, Collections.singletonList("files"));
        builder.setTestMode(true);
        try (ConfigFactory factory = builder.build())
            {
            Set<String> ids = ((DefaultConfigFactory) factory).ctx.getStorageProviders().keySet();
            for (String id : ids)
                { assertTrue(id.equals("files") || id.equals("defaults") || id.startsWith("RAM-"), "unexpected storage "+id); }
            assertTrue(ids.contains("RAM-RUNTIME"), ids.toString());
            }
        }
}
//___EOF___
