package org.metabit.platform.support.config.source.mounted;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFeature;

import static org.junit.jupiter.api.Assertions.*;

/** MLIB-180: the secret value limit is lowering only, also in code. */
class SecretDirectoryStorageTest
{
    @Test
    void limitIsCappedAtOneMiB()
        {
        assertEquals(1024*1024, SecretDirectoryStorage.effectiveMaxValueSize(null, null));
        assertEquals(1024*1024, SecretDirectoryStorage.effectiveMaxValueSize(64*1024*1024, null), "not even code may raise it");
        assertEquals(4096, SecretDirectoryStorage.effectiveMaxValueSize(4096, null));
        assertEquals(0, SecretDirectoryStorage.effectiveMaxValueSize(-1, null));
        }

    @Test
    void settingIsUseMinimum()
        {
        assertEquals(ConfigFeature.SettingOverride.USE_MINIMUM, MountedSecretsFeatures.MAX_VALUE_SIZE.getSettingOverride());
        assertEquals("MOUNTED_SECRETS_MAX_VALUE_SIZE", MountedSecretsFeatures.MAX_VALUE_SIZE.name());
        }
}
//___EOF___
