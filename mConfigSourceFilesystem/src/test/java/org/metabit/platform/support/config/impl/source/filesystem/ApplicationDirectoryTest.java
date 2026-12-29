package org.metabit.platform.support.config.impl.source.filesystem;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * the launch-folder detection (since 0.9.2), one test per kind of start; all input through a fake environment, so it
 * runs on any OS without a real launcher.
 */
class ApplicationDirectoryTest
{
    /** a fake JVM: properties, class loader, code sources, process command */
    static final class FakeEnvironment implements ApplicationDirectory.Environment
        {
        final Map<String, String> properties = new HashMap<>();
        final Map<String, URI>    codeSources = new HashMap<>();
        final List<String>        classesAskedFor = new ArrayList<>();
        boolean systemLoader = true;
        String  loaderClass;
        String  command;
        URI     library;

        FakeEnvironment()
            {
            properties.put("path.separator", ":");
            properties.put("user.dir", "/home/me/work");
            }

        FakeEnvironment with(String key, String value)
            {
            properties.put(key, value);
            return this;
            }

        @Override public String property(String name) { return properties.get(name); }
        @Override public boolean loadedBySystemClassLoader() { return systemLoader; }
        @Override public String loaderClassName() { return loaderClass; }
        @Override public URI codeSourceOf(String className) { classesAskedFor.add(className); return codeSources.get(className); }
        @Override public String processCommand() { return command; }
        @Override public URI libraryCodeSource() { return library; }
        }

    private static Path detect(FakeEnvironment env)
        { return ApplicationDirectory.detect(env).directory; }

    @Test
    void notLoadedByTheSystemClassLoaderHasNone()
        {
        FakeEnvironment env = new FakeEnvironment().with("java.class.path", "/opt/tomcat/bin/bootstrap.jar")
                .with("sun.java.command", "org.apache.catalina.startup.Bootstrap start");
        env.systemLoader = false;
        assertNull(detect(env), "a webapp or plugin loader: the container's folder is no installation of ours");
        env.loaderClass = "org.eclipse.jetty.ee10.webapp.WebAppClassLoader";
        assertNull(detect(env), "Jetty's webapp loader is a container's");
        env.loaderClass = "org.springframework.bootstrap.Something";
        assertNull(detect(env), "only Spring Boot's loader package, not a look-alike prefix");
        }

    @Test
    void springBootExecutableJarIsTheApplication()
        {
        FakeEnvironment env = new FakeEnvironment().with("java.class.path", "/opt/shop/shop.jar")
                .with("sun.java.command", "/opt/shop/shop.jar");
        env.systemLoader = false;
        env.loaderClass = "org.springframework.boot.loader.launch.LaunchedClassLoader"; // Boot 3.2+
        assertEquals(Paths.get("/opt/shop"), detect(env));
        env.loaderClass = "org.springframework.boot.loader.LaunchedURLClassLoader"; // Boot 2.x to 3.1
        assertEquals(Paths.get("/opt/shop"), detect(env));
        }

    @Test
    void jpackageLauncherFolder()
        {
        FakeEnvironment env = new FakeEnvironment().with("jpackage.app-path", "/opt/roadrunner/bin/RoadRunner")
                .with("java.class.path", "/opt/roadrunner/lib/app/roadrunner.jar");
        assertEquals(Paths.get("/opt/roadrunner/bin"), detect(env), "jpackage first, before the class path");
        }

    @Test
    void nativeImageExecutableFolder()
        {
        FakeEnvironment env = new FakeEnvironment().with("org.graalvm.nativeimage.imagecode", "runtime");
        env.command = "/usr/local/roadrunner/mconfig";
        assertEquals(Paths.get("/usr/local/roadrunner"), detect(env));
        env.command = null;
        assertNull(detect(env), "native image without a known executable");
        // at build time (imagecode=buildtime) the normal rules apply
        FakeEnvironment build = new FakeEnvironment().with("org.graalvm.nativeimage.imagecode", "buildtime")
                .with("java.class.path", "/opt/x/x.jar");
        assertEquals(Paths.get("/opt/x"), detect(build));
        }

    @Test
    void singleJarOnTheClassPath()
        {
        assertEquals(Paths.get("/opt/roadrunner"),
                detect(new FakeEnvironment().with("java.class.path", "/opt/roadrunner/roadrunner.jar")));
        assertEquals(Paths.get("/home/me/work/dist"),
                detect(new FakeEnvironment().with("java.class.path", "dist/roadrunner.jar")), "relative: against user.dir");
        assertEquals(Paths.get("/opt/roadrunner"),
                detect(new FakeEnvironment().with("java.class.path", "/opt/roadrunner/lib/roadrunner.jar")), "lib stands for its parent");
        assertEquals(Paths.get("/opt/roadrunner/Lib"),
                detect(new FakeEnvironment().with("java.class.path", "/opt/roadrunner/Lib/roadrunner.jar")), "only 'lib' exactly");
        assertEquals(Paths.get("/opt/roadrunner/libs"),
                detect(new FakeEnvironment().with("java.class.path", "/opt/roadrunner/libs/roadrunner.jar")), "only 'lib' exactly");
        }

    @Test
    void classPathWithSeveralEntriesUsesTheMainClass()
        {
        FakeEnvironment env = new FakeEnvironment().with("java.class.path", "/opt/rr/lib/a.jar:/opt/rr/lib/rr.jar")
                .with("sun.java.command", "com.acme.rr.Main --port 1");
        env.codeSources.put("com.acme.rr.Main", URI.create("file:/opt/rr/lib/rr.jar"));
        assertEquals(Paths.get("/opt/rr"), detect(env), "Gradle application layout: bin/ + lib/");
        assertEquals(List.of("com.acme.rr.Main"), env.classesAskedFor);
        }

    @Test
    void commandStartingWithAJar()
        {
        assertEquals(Paths.get("/home/me/work/build"),
                detect(new FakeEnvironment().with("java.class.path", "a.jar:b.jar").with("sun.java.command", "build/rr.jar --verbose")),
                "relative JAR in the command: against user.dir");
        assertEquals(Paths.get("/opt/my apps/rr"),
                detect(new FakeEnvironment().with("java.class.path", "a.jar:b.jar").with("sun.java.command", "/opt/my apps/rr/rr.jar other.jar")),
                "a path with spaces ends at the first .jar followed by a space");
        }

    @Test
    void moduleAndClassIsStripped()
        {
        FakeEnvironment env = new FakeEnvironment().with("sun.java.command", "com.acme.rr/com.acme.rr.Main");
        env.codeSources.put("com.acme.rr.Main", URI.create("file:/opt/rr/mods/rr.jar"));
        assertEquals(Paths.get("/opt/rr/mods"), detect(env));
        assertEquals(List.of("com.acme.rr.Main"), env.classesAskedFor);
        }

    @Test
    void classFolderHasNone()
        {
        FakeEnvironment env = new FakeEnvironment().with("java.class.path", "/home/me/rr/target/classes:/home/me/.m2/x.jar")
                .with("sun.java.command", "com.acme.rr.Main");
        env.codeSources.put("com.acme.rr.Main", URI.create("file:/home/me/rr/target/classes/"));
        assertNull(detect(env), "the bundled defaults in a class folder would be read again as APPLICATION");
        assertNull(detect(new FakeEnvironment().with("java.class.path", "/home/me/rr/target/classes")), "a single class folder neither");
        }

    @Test
    void jrtCodeSourceHasNone()
        {
        FakeEnvironment env = new FakeEnvironment().with("sun.java.command", "com.acme.rr/com.acme.rr.Main");
        env.codeSources.put("com.acme.rr.Main", URI.create("jrt:/com.acme.rr"));
        assertNull(detect(env), "a jlink image: no file");
        env.codeSources.put("com.acme.rr.Main", URI.create("jrt:/com.acme.rr/rr.jar"));
        assertNull(detect(env), "a jrt: path ending in .jar is no file either");
        }

    @Test
    void unknownMainClassAndNothingKnownHaveNone()
        {
        assertNull(detect(new FakeEnvironment().with("sun.java.command", "com.acme.Unknown")));
        assertNull(detect(new FakeEnvironment()));
        }

    @Test
    void libraryFolderAsIn091()
        {
        FakeEnvironment env = new FakeEnvironment();
        env.library = URI.create("file:/opt/rr/lib/mconfigsourcefilesystem-0.9.2.jar");
        assertEquals(Paths.get("/opt/rr/lib"), ApplicationDirectory.libraryFolder(env), "no lib rule for the former folder");
        env.library = URI.create("jar:file:/opt/rr/rr.jar!/BOOT-INF/lib/x.jar!/");
        assertNull(ApplicationDirectory.libraryFolder(env));
        env.library = null;
        assertNull(ApplicationDirectory.libraryFolder(env));
        }
    // reading the command line (leadingJar, main class): core's LaunchDetectionTest
}
//___EOF___
