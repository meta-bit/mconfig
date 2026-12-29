package org.metabit.platform.support.config.facts;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** how the program was started (LaunchDetection, since 0.9.2) */
class LaunchDetectionTest
{
    /** an environment with given properties and manifests */
    private static final class Env implements LaunchDetection.Environment
        {
        final Map<String, String> properties = new HashMap<>();
        final Map<Path, Manifest> manifests  = new HashMap<>();
        Path                      manifestAsked;
        List<String>              commandLine;

        Env set(String name, String value)
            { properties.put(name, value); return this; }

        /** the process's command line: executable, then arguments */
        Env process(String... commandLine)
            { this.commandLine = Arrays.asList(commandLine); return this; }

        Env command(String command)
            { return set("sun.java.command", command); }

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
        @Override public Manifest manifestOf(Path jar) { manifestAsked = jar; return manifests.get(jar); }
        @Override public List<String> processCommandLine() { return commandLine; }
        }

    private static final String JAVA = "/usr/lib/jvm/java-21-openjdk-amd64/bin/java";

    @Test
    void withoutSunJavaCommandTheJavaLaunchersCommandLine()
        {
        assertEquals("com.acme.Main", LaunchDetection.mainClass(new Env().process(JAVA, "-Xmx1g", "-cp", "a.jar:b.jar",
                "-Dx=y", "--add-opens", "java.base/java.lang=ALL-UNNAMED", "-javaagent:agent.jar", "com.acme.Main", "--port", "80")),
                "options and their values skipped, the program's arguments left out");
        assertEquals("com.acme.Main", LaunchDetection.mainClass(new Env().process(JAVA, "--module-path", "mods", "-m", "shop.module/com.acme.Main")));
        assertEquals("com.acme.Main", LaunchDetection.mainClass(new Env().process(JAVA, "--module=shop.module/com.acme.Main")));
        assertEquals("com.acme.Main", LaunchDetection.mainClass(new Env().process("C:\\jdk\\bin\\javaw.exe", "-cp", "x", "com.acme.Main")), "Windows");

        Path jar = Paths.get("/opt/my apps/shop.jar").toAbsolutePath();
        Env jarEnv = new Env().process(JAVA, "-Dspring.profiles.active=prod", "-jar", jar.toString(), "--debug")
                .manifest(jar, "org.springframework.boot.loader.launch.JarLauncher", "com.acme.ShopApplication");
        assertEquals("com.acme.ShopApplication", LaunchDetection.mainClass(jarEnv), "-jar: the JAR's manifest, a path with a space");
        assertEquals(jar.toString(), LaunchDetection.command(jarEnv), "the JAR only, without the program's arguments");
        }

    @Test
    void theCommandLineIsNotGuessedAt()
        {
        assertNull(LaunchDetection.command(null, Arrays.asList("/opt/host/bin/render", "-cp", "x", "com.acme.Main")),
                "a program embedding the JVM through JNI: its command line is its own");
        assertNull(LaunchDetection.command(null, Arrays.asList(JAVA, "@options", "com.acme.Main")), "an argument file: content not visible");
        assertNull(LaunchDetection.command(null, Arrays.asList(JAVA, "Hello.java")), "a source file");
        assertNull(LaunchDetection.command(null, Arrays.asList(JAVA, "-jar", "shop.war")), "-jar with a file not named .jar");
        assertNull(LaunchDetection.command(null, Arrays.asList(JAVA, "-cp")), "an option without its value");
        assertNull(LaunchDetection.command(null, Arrays.asList(JAVA, "-version")));
        assertNull(LaunchDetection.command(null, Collections.singletonList(JAVA)));
        assertNull(LaunchDetection.command(null, null));
        assertEquals("com.acme.Main x", LaunchDetection.command(" com.acme.Main x ", Arrays.asList(JAVA, "other.Main")),
                "sun.java.command wins");
        }

    /** started by the test below in a JVM of its own; prints both sources */
    public static final class Probe
        {
        public static void main(String[] args)
            {
            System.out.println("property="+System.getProperty("sun.java.command"));
            System.out.println("fromCommandLine="+LaunchDetection.command(null, LaunchDetection.system().processCommandLine()));
            }
        }

    @Test
    void aRealJavaLaunchersCommandLineGivesWhatSunJavaCommandStartsWith() throws Exception
        {
        // real input: a JVM started with java -cp, options and program arguments (surefire's own fork uses an
        // argument file, which the fallback rightly refuses to guess at)
        String launcher = ProcessHandle.current().info().command().orElse(null);
        assumeTrue(launcher != null, "the test JVM's executable is not known");
        String classPath = Paths.get(LaunchDetection.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                +java.io.File.pathSeparator+Paths.get(Probe.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Process process = new ProcessBuilder(launcher, "-Xmx64m", "-Dmconfig.probe=1", "-cp", classPath, Probe.class.getName(), "--port", "80")
                .redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(process.waitFor(60, java.util.concurrent.TimeUnit.SECONDS), "probe JVM did not end");
        assertTrue(output.contains("fromCommandLine="+Probe.class.getName()+System.lineSeparator()), output);
        assertTrue(output.contains("property="+Probe.class.getName()+" --port 80"), output);
        }

    @Test
    void mainClassFromTheCommandLine()
        {
        assertEquals("com.acme.Main", LaunchDetection.mainClass(new Env().command("com.acme.Main --port 80")));
        assertEquals("com.acme.Main", LaunchDetection.mainClass(new Env().command("shop.module/com.acme.Main")), "java -m module/class");
        assertNull(LaunchDetection.mainClass(new Env()), "nothing known");
        assertNull(LaunchDetection.mainClass(new Env().command("   ")));
        assertNull(LaunchDetection.mainClass(new Env().command("not-a-class!")));
        }

    @Test
    void aSpringBootJarNamesTheApplicationInStartClass()
        {
        Path jar = Paths.get("/opt/my apps/shop.jar").toAbsolutePath();
        Env env = new Env().command(jar+" --spring.profiles.active=prod")
                .manifest(jar, "org.springframework.boot.loader.launch.JarLauncher", "com.acme.ShopApplication");
        assertEquals("com.acme.ShopApplication", LaunchDetection.mainClass(env), "a path with a space, Start-Class wins");
        }

    @Test
    void aJarStartedRelativeToTheWorkingDirectory()
        {
        Path base = Paths.get("/srv/shop").toAbsolutePath();
        Env env = new Env().command("lib/shop.jar").set("user.dir", base.toString())
                .manifest(base.resolve("lib/shop.jar"), "com.acme.Main", null);
        assertEquals("com.acme.Main", LaunchDetection.mainClass(env));
        assertEquals(base.resolve("lib/shop.jar"), env.manifestAsked);
        assertNull(LaunchDetection.mainClass(new Env().command("/opt/other.jar")), "a JAR without a readable manifest");
        }

    @Test
    void withoutSunJavaCommandASingleJarClassPathIsTheJarStarted()
        {
        Path jar = Paths.get("/opt/shop/shop.jar").toAbsolutePath();
        Env env = new Env().set("java.class.path", jar.toString()).set("path.separator", ":")
                .manifest(jar, "com.acme.Main", null);
        assertEquals("com.acme.Main", LaunchDetection.mainClass(env), "java -jar sets java.class.path to the JAR (standard)");
        assertNull(LaunchDetection.mainClass(new Env().set("java.class.path", jar+":/opt/lib/x.jar").set("path.separator", ":")),
                "several entries: not the JAR started");
        }

    @Test
    void leadingJarOfACommandLine()
        {
        assertEquals("app.jar", LaunchDetection.leadingJar("app.jar a b"));
        assertNull(LaunchDetection.leadingJar("com.acme.Main x.jar"), "a main class first; a later .jar is an argument");
        assertEquals("C:\\Program Files\\RR\\rr.jar", LaunchDetection.leadingJar("C:\\Program Files\\RR\\rr.jar --x"));
        assertEquals("/opt/my apps/RR.JAR", LaunchDetection.leadingJar("/opt/my apps/RR.JAR"));
        assertNull(LaunchDetection.mainClassOfCommand("app.jar com.acme.Main"), "a JAR first: no main class on the command line");
        }

    @Test
    void theProgramsOwnClassLoader()
        {
        assertTrue(LaunchDetection.isLaunchingLoader(ClassLoader.getSystemClassLoader()));
        assertFalse(LaunchDetection.isLaunchingLoader(null));
        assertFalse(LaunchDetection.isLaunchingLoader(new ClassLoader(null) { }), "a container's or plugin host's loader");
        assertTrue(LaunchDetection.isSpringBootLoader("org.springframework.boot.loader.launch.LaunchedClassLoader"));
        assertFalse(LaunchDetection.isSpringBootLoader("org.apache.catalina.loader.ParallelWebappClassLoader"));
        }
}
//___EOF___
