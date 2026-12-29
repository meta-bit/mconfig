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

    /** MLIB-204 D8: in a flat directory with a prefix, only the prefix's files count for the change check. */
    @Test
    void fingerprintWithPrefixIgnoresOtherConfigurationsFiles(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception
        {
        java.nio.file.Files.write(dir.resolve("admin_password"), new byte[]{1});
        java.nio.file.Files.write(dir.resolve("db_password"), new byte[]{1});
        String admin = SecretDirectoryStorage.fingerprint(dir, "admin_");
        String all = SecretDirectoryStorage.fingerprint(dir, null);
        assertTrue(admin.contains("admin_password") && !admin.contains("db_password"), admin);

        java.nio.file.Files.write(dir.resolve("db_password"), new byte[]{1, 2, 3});
        java.nio.file.Files.write(dir.resolve("db_token"), new byte[]{1});
        assertEquals(admin, SecretDirectoryStorage.fingerprint(dir, "admin_"), "another configuration's files changed");
        assertNotEquals(all, SecretDirectoryStorage.fingerprint(dir, null), "without a prefix every file counts");

        java.nio.file.Files.write(dir.resolve("admin_password"), new byte[]{1, 2});
        assertNotEquals(admin, SecretDirectoryStorage.fingerprint(dir, "admin_"), "an own file changed");
        }
}
//___EOF___
