package org.metabit.platform.support.config.source.hardcoded;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;
import org.metabit.platform.support.config.interfaces.StorageCategory;
import org.metabit.platform.support.config.source.hardcoded.provider.ClasspathConfigSchemaProvider;
import org.metabit.platform.support.config.spi.SingleInstanceStorageProvider;

/** describes this module: configurations and schemas bundled as class path resources, and its settings ({@link JarFeatures}). */
public final class JarModule implements ConfigModuleInterface
{
    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder("source-jar")
                .capability(JarFeatures.CAPABILITY_ID, JarFeatures.PREFIX)
                .features(JarFeatures.ALL)
                .storage("JAR", StorageCategory.BUNDLED,
                        ()->new SingleInstanceStorageProvider(JARConfigSource.STORAGE_ID, "JAR resources", JARConfigSource::runsHere, JARConfigSource::new))
                .schemaProvider("classpath", ()->new ClasspathConfigSchemaProvider())
                .build();
        }
}
//___EOF___
