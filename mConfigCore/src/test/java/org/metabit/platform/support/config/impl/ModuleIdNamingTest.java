package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-169, naming rule for first-party module IDs (author, 2026-11-28): the JPMS module name without
 * {@code metabit.mconfig.}, dots turned into hyphens ({@code metabit.mconfig.source.vault} → {@code source-vault}).
 * Modules without a {@code module-info} (class path only) follow the same convention by their would-be name.
 * <p>
 * Reads the source tree, so it needs no module's classes: the module-info name, the class named in the module
 * service file, and the ID passed to {@code ConfigModuleDescriptor.builder(...)} in that class.
 */
class ModuleIdNamingTest
{
    private static final String  SERVICE_FILE = "src/main/resources/META-INF/services/org.metabit.platform.support.config.interfaces.ConfigModuleInterface";
    private static final Pattern MODULE_NAME  = Pattern.compile("\\bmodule\\s+([\\w.]+)\\s*\\{");
    private static final Pattern BUILDER_ID   = Pattern.compile("ConfigModuleDescriptor\\.builder\\(\\s*(?:\"([^\"]+)\"|MODULE_ID)\\s*\\)");

    /** modules without module-info.java, by directory: the JPMS name they would have. */
    private static final Map<String, String> CLASS_PATH_ONLY = new HashMap<>();
    static
        {
        CLASS_PATH_ONLY.put("mConfigSourceKubernetes", "metabit.mconfig.source.kubernetes");
        CLASS_PATH_ONLY.put("mConfigSourceKubernetesFabric8", "metabit.mconfig.source.kubernetes.fabric8");
        CLASS_PATH_ONLY.put("mConfigSourceZooKeeper", "metabit.mconfig.source.zookeeper");
        }

    @Test
    void moduleIdsFollowTheJpmsModuleNames() throws IOException
        {
        Path repoRoot = Paths.get("..").toAbsolutePath().normalize();
        Assumptions.assumeTrue(Files.isRegularFile(repoRoot.resolve("mConfigCore").resolve(SERVICE_FILE)), "not run inside the mConfig source tree");
        Map<String, String> expected = new TreeMap<>();
        Map<String, String> actual = new TreeMap<>();
        try (DirectoryStream<Path> modules = Files.newDirectoryStream(repoRoot))
            {
            for (Path module : modules)
                {
                Path serviceFile = module.resolve(SERVICE_FILE);
                if (!Files.isRegularFile(serviceFile))
                    { continue; }
                String dir = module.getFileName().toString();
                String jpmsName = jpmsName(module, dir);
                assertNotNull(jpmsName, dir+": no module-info.java and no entry in CLASS_PATH_ONLY");
                for (String className : classNames(serviceFile))
                    {
                    expected.put(dir+" "+className, idFor(jpmsName));
                    actual.put(dir+" "+className, builderID(module, className));
                    }
                }
            }
        assertFalse(actual.isEmpty());
        assertEquals(expected, actual);
        }

    @Test
    void ruleExamples()
        {
        assertEquals("source-vault", idFor("metabit.mconfig.source.vault"));
        assertEquals("format-json-jackson", idFor("metabit.mconfig.format.json.jackson"));
        assertEquals("core", idFor("metabit.mconfig.core"));
        }

    static String idFor(String jpmsName)
        {
        String prefix = "metabit.mconfig.";
        assertTrue(jpmsName.startsWith(prefix), jpmsName);
        return jpmsName.substring(prefix.length()).replace('.', '-');
        }

    private static String jpmsName(Path module, String dir) throws IOException
        {
        Path moduleInfo = module.resolve("src/main/java/module-info.java");
        if (!Files.isRegularFile(moduleInfo))
            { return CLASS_PATH_ONLY.get(dir); }
        Matcher m = MODULE_NAME.matcher(withoutComments(new String(Files.readAllBytes(moduleInfo), StandardCharsets.UTF_8)));
        assertTrue(m.find(), "no module declaration in "+moduleInfo);
        return m.group(1);
        }

    private static List<String> classNames(Path serviceFile) throws IOException
        {
        List<String> names = new ArrayList<>();
        for (String line : Files.readAllLines(serviceFile, StandardCharsets.UTF_8))
            {
            String name = line.replaceAll("#.*", "").trim();
            if (!name.isEmpty())
                { names.add(name); }
            }
        return names;
        }

    private static String builderID(Path module, String className) throws IOException
        {
        Path source = module.resolve("src/main/java/"+className.replace('.', '/')+".java");
        assertTrue(Files.isRegularFile(source), "no source for "+className);
        String text = new String(Files.readAllBytes(source), StandardCharsets.UTF_8);
        Matcher m = BUILDER_ID.matcher(text);
        assertTrue(m.find(), "no ConfigModuleDescriptor.builder(...) call in "+source);
        if (m.group(1) != null)
            { return m.group(1); }
        Matcher constant = Pattern.compile("MODULE_ID\\s*=\\s*\"([^\"]+)\"").matcher(text);
        assertTrue(constant.find(), "MODULE_ID constant not found in "+source);
        return constant.group(1);
        }

    private static String withoutComments(String s)
        {
        return s.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\n]*", "");
        }
}
//___EOF___
