package org.metabit.testing.platform.support.config.springboot;

import org.metabit.platform.support.config.ConfigDiscoveryInfo;
import org.metabit.platform.support.config.ConfigEvent;
import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.source.hardcoded.JarFeatures;

import java.util.Arrays;
import java.util.List;

/**
 * started from the Spring Boot executable JAR by {@code BootJarIT}; prints what mConfig found, one {@code RESULT}
 * line per finding. The bundled {@code app.properties} holds a value its schema rejects; {@code own.properties} sits
 * at the shared level {@code .config/} of the application, {@code libdefaults.properties} at that level of a
 * dependency JAR. Argument {@code applicationOnly}: set {@code JAR_SHARED_LEVEL_APPLICATION_ONLY}.
 */
public final class BootJarMain
{
    private BootJarMain() { }

    public static void main(String[] args) throws Exception
        {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", "springBootJarIT");
        if (Arrays.asList(args).contains("applicationOnly"))
            { builder.setFeature(JarFeatures.SHARED_LEVEL_APPLICATION_ONLY, true); }
        try (ConfigFactory factory = builder.build())
            {
            List<ConfigEvent> rejected = factory.validateAll();
            System.out.println("RESULT rejected="+rejected.size());
            for (ConfigEvent event : rejected)
                { System.out.println("RESULT rejected: "+event.getMessage()); }
            boolean listed = false;
            for (ConfigDiscoveryInfo info : factory.listAvailableConfigurations())
                { listed |= "app".equals(info.getConfigName()); }
            System.out.println("RESULT listed="+listed);
            System.out.println("RESULT port="+factory.getConfig("app").getString("port"));
            System.out.println("RESULT own="+valueOrAbsent(factory, "own", "own"));
            System.out.println("RESULT fromdep="+valueOrAbsent(factory, "libdefaults", "fromdep"));
            for (ConfigEvent event : factory.getEvents())
                {
                if (event.getKind() == ConfigEvent.Kind.IGNORED)
                    { System.out.println("RESULT ignored: "+event.getDetailCode()+" "+event.getAttributes().get("resource")); }
                }
            }
        }

    private static String valueOrAbsent(ConfigFactory factory, String config, String key)
        {
        try
            { return factory.getConfig(config).getString(key); }
        catch (ConfigException e)
            { return "absent"; }
        }
}
//___EOF___
