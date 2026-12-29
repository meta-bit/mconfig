package org.metabit.testing.platform.support.config.springboot;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-211: an application packaged as a Spring Boot executable JAR, started with {@code java -jar} as it would be
 * in production. Its bundled configuration and schema sit in {@code BOOT-INF/classes}, mConfig's modules and a
 * dependency JAR are nested JARs; resources have {@code jar:nested:} URLs.
 */
class BootJarIT
{
    /**
     * Until 0.9.1 schema discovery could not open {@code jar:nested:} URLs, so {@code validateAll()} found no schema
     * and reported nothing: a start-up check passed with invalid values. And the bundled file was read four times.
     */
    @Test
    void discoveryValidationAndListingWorkInsideABootJar() throws Exception
        {
        String output = runBootJar();
        assertTrue(output.contains("RESULT port=8080"), "the schema DEFAULT replaces the rejected value:\n"+output);
        assertTrue(output.contains("RESULT rejected=1"), "validateAll() reports the rejected value, once:\n"+output);
        assertTrue(output.contains("RESULT rejected: configuration \"app\": the value of key \"port\""), output);
        assertTrue(output.contains("RESULT listed=true"), "the bundled configuration is listed:\n"+output);
        assertFalse(output.contains("Failed to scan resources"), "the Boot JAR's resources can be scanned:\n"+output);
        }

    /** without JAR_SHARED_LEVEL_APPLICATION_ONLY: a dependency's file at .config/ is read, with a notice */
    @Test
    void aDependencysSharedLevelFileIsReadWithANotice() throws Exception
        {
        String output = runBootJar();
        assertTrue(output.contains("RESULT own=yes"), output);
        assertTrue(output.contains("RESULT fromdep=yes"), output);
        assertTrue(output.contains("bundled configuration .config/libdefaults.properties is read from")
                && output.contains("BOOT-INF/lib/integrationtestspringbootjarlib"), "names the dependency:\n"+output);
        assertTrue(output.contains("default from 0.9.10"), output);
        assertFalse(output.contains(".config/own.properties is read from"), "the application's own file is no notice:\n"+output);
        assertFalse(output.contains("RESULT ignored:"), "nothing is ignored without the setting:\n"+output);
        }

    /** with JAR_SHARED_LEVEL_APPLICATION_ONLY: only the application's own file at .config/ is read */
    @Test
    void withApplicationOnlyADependencysSharedLevelFileIsIgnored() throws Exception
        {
        String output = runBootJar("applicationOnly");
        assertTrue(output.contains("RESULT own=yes"), "the application's own file stays:\n"+output);
        assertTrue(output.contains("RESULT fromdep=absent"), "the dependency's file is ignored:\n"+output);
        assertTrue(output.contains(".config/libdefaults.properties in") && output.contains("is ignored"), output);
        assertTrue(output.contains("RESULT ignored: JAR_SHARED_LEVEL_DEPENDENCY_IGNORED jar:nested:")
                && output.contains("BOOT-INF/lib/integrationtestspringbootjarlib"), "an IGNORED event names the dependency's file:\n"+output);
        assertTrue(output.contains("RESULT rejected=1") && output.contains("RESULT port=8080"), "the other levels are unaffected:\n"+output);
        }

    private static String runBootJar(String... args) throws Exception
        {
        String name = System.getProperty("boot.jar");
        assertNotNull(name, "system property boot.jar not set; run via maven-failsafe-plugin");
        Path jar = Paths.get(name);
        assertTrue(Files.isRegularFile(jar), "Boot JAR not built: "+jar);
        List<String> command = new ArrayList<>(Arrays.asList(
                Paths.get(System.getProperty("java.home"), "bin", "java").toString(), "-jar", jar.toString()));
        command.addAll(Arrays.asList(args));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = process.getInputStream())
            { in.transferTo(out); }
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "process did not end");
        String output = out.toString(StandardCharsets.UTF_8);
        assertEquals(0, process.exitValue(), output);
        return output;
        }
}
//___EOF___
