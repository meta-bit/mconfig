package org.metabit.platform.support.config.source.hardcoded.provider;

import org.junit.jupiter.api.Test;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.*;

/** finding the application's own class path entry (MLIB-211) */
class ApplicationEntryTest
{
    /** an environment with given properties, module loader and manifests */
    private static final class Env implements ApplicationEntry.Environment
        {
        final Map<String, String>   properties = new HashMap<>();
        final Map<Path, Manifest>   manifests  = new HashMap<>();
        ClassLoader                 moduleLoader = ClassLoader.getSystemClassLoader();
        Path                        manifestAsked;

        Env command(String command)
            { properties.put("sun.java.command", command); return this; }

        Env manifest(Path jar, String mainClass, String startClass)
            {
            Manifest m = new Manifest();
            m.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
            if (mainClass != null) m.getMainAttributes().put(Attributes.Name.MAIN_CLASS, mainClass);
            if (startClass != null) m.getMainAttributes().putValue("Start-Class", startClass);
            manifests.put(jar, m);
            return this;
            }

        @Override public String property(String name) { return properties.get(name); }
        @Override public ClassLoader moduleLoader() { return moduleLoader; }
        @Override public Manifest manifestOf(Path jar) { manifestAsked = jar; return manifests.get(jar); }
        }

    @Test
    void aSpringBootJarsPrefixIsItsBootInfClasses() throws Exception
        {
        // the main class is the manifest's Start-Class (LaunchDetection); its URL gives the prefix
        Path jar = Paths.get("/opt/my apps/shop.jar").toAbsolutePath();
        Env env = new Env().command(jar+" --spring.profiles.active=prod")
                .manifest(jar, "org.springframework.boot.loader.launch.JarLauncher", ApplicationEntryTest.class.getName());
        String prefix = ApplicationEntry.detect(ApplicationEntryTest.class.getClassLoader(), env);
        assertNotNull(prefix);
        assertEquals(jar, env.manifestAsked);
        }

    @Test
    void thePrefixIsTheClassUrlWithoutTheClassFile()
        {
        String file = "com/acme/Main.class";
        assertEquals("jar:file:/opt/shop.jar!/", ApplicationEntry.prefixOf("jar:file:/opt/shop.jar!/com/acme/Main.class", file));
        assertEquals("jar:nested:/opt/shop.jar/!BOOT-INF/classes/!/",
                ApplicationEntry.prefixOf("jar:nested:/opt/shop.jar/!BOOT-INF/classes/!/com/acme/Main.class", file), "Spring Boot 3.2+");
        assertEquals("jar:file:/opt/shop.jar!/BOOT-INF/classes!/",
                ApplicationEntry.prefixOf("jar:file:/opt/shop.jar!/BOOT-INF/classes!/com/acme/Main.class", file), "Spring Boot up to 3.1");
        assertEquals("file:/home/dev/shop/target/classes/", ApplicationEntry.prefixOf("file:/home/dev/shop/target/classes/com/acme/Main.class", file));
        assertNull(ApplicationEntry.prefixOf("jar:file:/opt/shop.jar!/com/acme/Other.class", file));
        }

    @Test
    void theMainClassEntryOwnsItsResourcesAndNoOthers() throws Exception
        {
        ClassLoader loader = ApplicationEntryTest.class.getClassLoader();
        String prefix = ApplicationEntry.detect(loader, new Env().command(ApplicationEntryTest.class.getName()));
        assertNotNull(prefix, "the test class is found");
        URL ownClass = loader.getResource(ApplicationEntryTest.class.getName().replace('.', '/')+".class");
        assertTrue(ApplicationEntry.belongsTo(ownClass, prefix));
        URL junit = loader.getResource(Test.class.getName().replace('.', '/')+".class");
        assertFalse(ApplicationEntry.belongsTo(junit, prefix), "a dependency JAR is not the application's: "+junit);
        assertFalse(ApplicationEntry.belongsTo(ownClass, null), "no prefix, nothing belongs");
        }

    @Test
    void noneInsideAContainerOrPluginHost() throws Exception
        {
        try (URLClassLoader containerLoader = new URLClassLoader(new URL[0]))
            {
            Env env = new Env().command(ApplicationEntryTest.class.getName());
            env.moduleLoader = containerLoader; // mConfig loaded by another loader than the system's or Spring Boot's
            assertNull(ApplicationEntry.detect(ApplicationEntryTest.class.getClassLoader(), env));
            }
        }
}
//___EOF___
