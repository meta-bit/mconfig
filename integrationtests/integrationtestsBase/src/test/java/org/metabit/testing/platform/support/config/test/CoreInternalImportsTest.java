package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MLIB-170 phase C: core no longer exports its internal packages, and no first-party module's main code may use them.
 * Modules use the public API ({@code config}, {@code config.interfaces}, {@code config.spi}, …) only, as a
 * third-party module must.
 * <p>
 * The module system already refuses such imports on the module path; this check also covers the class path, where
 * nothing stops them, and names every offending line at once. Wildcard and static imports count; a class declared in
 * one of core's internal packages outside core counts too (it would see core's package-private classes on the class
 * path, and splits the package on the module path).
 */
class CoreInternalImportsTest
{
    /** core's internal packages, as regex alternatives after {@code org.metabit.platform.support.config.} */
    private static final String  INTERNAL  = "(?:impl|impl\\.entry|impl\\.logging|source\\.core)";
    private static final Pattern IMPORT    = Pattern.compile("^\\s*import\\s+(?:static\\s+)?org\\.metabit\\.platform\\.support\\.config\\."+INTERNAL+"\\.(?:[A-Z][\\w$.]*|\\*)\\s*;", Pattern.MULTILINE);
    private static final Pattern DECLARES  = Pattern.compile("^\\s*package\\s+org\\.metabit\\.platform\\.support\\.config\\."+INTERNAL+"\\s*;", Pattern.MULTILINE);
    /** a fully qualified use in code, without an import; searched in code with comments and strings removed */
    private static final Pattern QUALIFIED = Pattern.compile("(?<![\\w.])org\\.metabit\\.platform\\.support\\.config\\."+INTERNAL+"\\.[A-Z]\\w*");
    private static final Pattern NOT_CODE  = Pattern.compile("/\\*.*?\\*/|//[^\\n]*|\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])+'", Pattern.DOTALL);

    @Test
    void noMainCodeOutsideCoreUsesCoreInternals() throws IOException
        {
        Path root = findRepositoryRoot();
        Assumptions.assumeTrue(root != null, "repository root not found; the check needs the source tree");
        List<Path> sources = mainSources(root);
        assertTrue(sources.size() > 100, "too few sources found, the scan is broken: "+sources.size());

        List<String> offences = new ArrayList<>();
        for (Path file : sources)
            {
            String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            Matcher m = IMPORT.matcher(text);
            while (m.find())
                { offences.add(root.relativize(file)+": "+m.group().trim()); }
            if (DECLARES.matcher(text).find())
                { offences.add(root.relativize(file)+": declares a class in a core-internal package"); }
            Matcher q = QUALIFIED.matcher(codeOnly(text));
            while (q.find())
                { offences.add(root.relativize(file)+": uses "+q.group()); }
            }
        assertEquals(new ArrayList<String>(), offences,
                "main code outside mConfigCore must use the public API only (config, config.interfaces, config.spi, ...)");
        }

    @Test
    void theCheckWouldNoticeAnOffence()
        {
        assertTrue(IMPORT.matcher("import org.metabit.platform.support.config.impl.ConfigFactorySettings;").find());
        assertTrue(IMPORT.matcher("import org.metabit.platform.support.config.impl.*;").find());
        assertTrue(IMPORT.matcher("import static org.metabit.platform.support.config.impl.logging.NullLogging.getSingletonInstance;").find());
        assertTrue(IMPORT.matcher("import org.metabit.platform.support.config.source.core.InMemoryLayerStorage;").find());
        assertTrue(DECLARES.matcher("package org.metabit.platform.support.config.impl;").find());
        // a module's own packages below impl are not core's
        assertTrue(!IMPORT.matcher("import org.metabit.platform.support.config.impl.source.filesystem.FileConfigStorage;").find());
        assertTrue(!IMPORT.matcher("import org.metabit.platform.support.config.spi.LogSafe;").find());
        assertTrue(!DECLARES.matcher("package org.metabit.platform.support.config.impl.format.ini;").find());
        // fully qualified in code counts; in a comment or a string it does not (loading a class by name is fine)
        assertTrue(QUALIFIED.matcher(codeOnly("x = org.metabit.platform.support.config.impl.ModuleContributions.createAll(k, t, null);")).find());
        assertTrue(!QUALIFIED.matcher(codeOnly("// see org.metabit.platform.support.config.impl.LayeredConfiguration")).find());
        assertTrue(!QUALIFIED.matcher(codeOnly("/** {@link org.metabit.platform.support.config.impl.ConfigSearchList} */")).find());
        assertTrue(!QUALIFIED.matcher(codeOnly("Class.forName(\"org.metabit.platform.support.config.impl.DefaultConfigFactory\");")).find());
        assertTrue(!QUALIFIED.matcher(codeOnly("x = org.metabit.platform.support.config.impl.source.filesystem.FileConfigStorage.ID;")).find());
        }

    /** the text with comments, string and character literals blanked out */
    private static String codeOnly(String text)
        {
        return NOT_CODE.matcher(text).replaceAll(" ");
        }

    /** every .java under some module's src/main/java, except mConfigCore's; build output, worktrees and examples skipped. */
    private static List<Path> mainSources(Path root) throws IOException
        {
        Path core = root.resolve("mConfigCore");
        try (Stream<Path> walk = Files.walk(root))
            {
            return walk
                    .filter(p->p.toString().endsWith(".java"))
                    .filter(p->!p.startsWith(core))
                    .filter(p->!p.startsWith(root.resolve(".claude")) && !p.startsWith(root.resolve("examples")))
                    .filter(p->p.toString().replace('\\', '/').contains("/src/main/java/"))
                    .filter(p->!p.toString().replace('\\', '/').contains("/target/"))
                    .collect(Collectors.toList());
            }
        }

    private static Path findRepositoryRoot()
        {
        Path candidate = Paths.get("").toAbsolutePath();
        while (candidate != null)
            {
            if (Files.isDirectory(candidate.resolve("mConfigCore")) && Files.isDirectory(candidate.resolve("integrationtests")))
                { return candidate; }
            candidate = candidate.getParent();
            }
        return null;
        }
}
//___EOF___
