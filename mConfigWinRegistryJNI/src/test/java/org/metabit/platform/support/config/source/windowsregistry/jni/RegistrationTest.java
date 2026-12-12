package org.metabit.platform.support.config.source.windowsregistry.jni;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.StorageInstanceSpec;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigStorageProvider;
import org.metabit.platform.support.config.interfaces.StorageCategory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** the storage is contributed through the module descriptor (since 0.9.0, MLIB-169), with its category. */
public class RegistrationTest {
    @Test
    public void testServiceRegistration() {
        boolean found = new WinRegistryJNIModule().describe().getContributions(ConfigModuleDescriptor.ContributionKind.STORAGE).stream()
                .map(contribution -> contribution.getSupplier().get())
                .filter(ConfigStorageProvider.class::isInstance)
                .map(ConfigStorageProvider.class::cast)
                .filter(provider -> WindowsRegistryJNISource.STORAGE_ID.equals(provider.getStorageID()))
                .anyMatch(provider -> provider.createInstance(StorageInstanceSpec.builder(WindowsRegistryJNISource.STORAGE_ID).build(), null)
                        instanceof WindowsRegistryJNISource);
        assertTrue(found, "WindowsRegistryJNISource should be contributed by the module's descriptor");
    }

    @Test
    public void storageIsLocal() {
        ConfigModuleDescriptor d = new WinRegistryJNIModule().describe();
        assertEquals(StorageCategory.LOCAL, d.getContributions(ConfigModuleDescriptor.ContributionKind.STORAGE).get(0).getCategory());
    }
}
//___EOF___
