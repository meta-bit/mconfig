package org.metabit.platform.support.config.source.hardcoded;

import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigFeatureBase;
import org.metabit.platform.support.config.ConfigFeatureInterface;

import java.util.List;

/**
 * mConfig settings (features) of the JAR module, the bundled configuration on the class path. Set them in code with
 * {@code ConfigFactoryBuilder.setFeature(JarFeatures.…, value)}, or in the component file by name.
 *
 * @since 0.9.2
 */
public final class JarFeatures
{
    /** the prefix of the names of these settings; owned by the capability {@value #CAPABILITY_ID}. */
    public static final String PREFIX = "JAR_";

    /** the capability that owns {@link #PREFIX}; only the JAR module provides it. */
    public static final String CAPABILITY_ID = "jar";

    /**
     * the shared class path level {@code .config/<config>.<ext>} is read only from the application's own class path
     * entry: the JAR started with {@code java -jar}, an executable Spring Boot JAR's {@code BOOT-INF/classes}, or
     * the class folder or JAR of the main class. Files at that level in dependency JARs are ignored with a WARNING;
     * libraries put their configuration at {@code .config/<company>/<app>/}. Schemas at that level likewise.
     * <p>
     * Where the application's own entry cannot be identified (servlet containers, plugin hosts, unknown launchers),
     * the level then reads nothing. A single ("fat") JAR merges its dependencies into one entry, so it cannot tell
     * them apart. The levels {@code .config/<company>/<app>/} and {@code .config/<app>/} are not affected.
     * <p>
     * Default: false (every class path entry, as before); planned to become true in 0.9.10. While it is false,
     * a WARNING names a file at that level that is read from a dependency.
     */
    public static final ConfigFeatureInterface SHARED_LEVEL_APPLICATION_ONLY =
            new ConfigFeatureBase(PREFIX+"SHARED_LEVEL_APPLICATION_ONLY", ConfigFeature.ValueType.BOOLEAN, Boolean.FALSE);

    /** all settings of this module. */
    public static final List<ConfigFeatureInterface> ALL = List.of(SHARED_LEVEL_APPLICATION_ONLY);

    private JarFeatures() { }
}
//___EOF___
