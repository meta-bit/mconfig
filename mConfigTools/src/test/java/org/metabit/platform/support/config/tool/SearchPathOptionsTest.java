package org.metabit.platform.support.config.tool;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigLocation;
import org.metabit.platform.support.config.ConfigScope;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** -P / --exclusive, the %SCOPE suffix, and a file in place of the shortened syntax. */
class SearchPathOptionsTest
{
    @TempDir
    Path dir;

    private static Main.ConfigContext context(String shortened, CommonOptions opts)
        {
        Main main = new Main();
        main.shortened = shortened;
        return new Main.ConfigContext(main, opts, true);
        }

    private static CommonOptions options(String company, String application, List<String> paths, boolean exclusive)
        {
        CommonOptions opts = new CommonOptions();
        opts.company = company;
        opts.application = application;
        opts.paths = paths;
        opts.exclusive = exclusive;
        return opts;
        }

    private static List<ConfigLocation> fileLocations(ConfigFactory factory)
        {
        return factory.getSearchList().stream().filter(l->l.toLocationString().contains(":files:")).collect(Collectors.toList());
        }

    private Path writeProperties(String name, String content) throws IOException
        {
        Path file = dir.resolve(name);
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        return file;
        }

    // --- %SCOPE suffix ---

    @Test
    void scopeSuffixIsParsedAndRemoved()
        {
        Main.ConfigContext ctx = context("acme:shop:network@server/port%user,HOST", options(null, null, null, false));
        assertEquals("network", ctx.configName);
        assertEquals("server/port", ctx.key);
        assertEquals(Arrays.asList(ConfigScope.USER, ConfigScope.HOST), ctx.scopes);
        }

    @Test
    void percentFollowedByNoScopeStaysInTheKey()
        {
        Main.ConfigContext ctx = context("acme:shop:network@load%max", options(null, null, null, false));
        assertEquals("load%max", ctx.key);
        assertTrue(ctx.scopes.isEmpty());
        }

    @Test
    void commandWithoutScopesRefusesTheSuffix()
        {
        Main.ConfigContext ctx = context("acme:shop:network%USER", options(null, null, null, false));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, ()->ctx.validate(true, false));
        assertTrue(e.getMessage().contains("scope"), e.getMessage());
        ctx.validate(true, false, true); // get / set take it
        }

    // --- -P ---

    @Test
    void scopedPathKeepsItsScopeAndBecomesAbsolute()
        {
        Object[] plain = Main.ConfigContext.splitScopedPath("conf");
        assertNull(plain[0]);
        assertTrue(Path.of((String) plain[1]).isAbsolute());
        Object[] scoped = Main.ConfigContext.splitScopedPath("user:/tmp/x");
        assertEquals(ConfigScope.USER, scoped[0]);
        assertEquals(Path.of("/tmp/x").toAbsolutePath().toString(), scoped[1]);
        assertThrows(IllegalArgumentException.class, ()->Main.ConfigContext.splitScopedPath("HSOT:/tmp/x"));
        }

    @Test
    void exclusiveWithoutPathIsRefused()
        {
        Main.ConfigContext ctx = context("acme:shop:network", options(null, null, null, true));
        assertThrows(IllegalArgumentException.class, ()->ctx.validate(true, false));
        }

    @Test
    void pathIsAddedToTheNormalSearch() throws IOException
        {
        writeProperties("network.properties", "port=1234\n");
        Main.ConfigContext ctx = context("acme:shop:network", options(null, null, Collections.singletonList(dir.toString()), false));
        ctx.validate(true, false);
        try (ConfigFactory factory = ctx.createBuilder().build())
            {
            assertEquals("1234", factory.getConfig("network").getString("port"));
            List<ConfigLocation> files = fileLocations(factory);
            assertTrue(files.size() > 1, "standard directories stay: "+files);
            assertTrue(files.stream().anyMatch(l->l.getScope() == ConfigScope.RUNTIME && l.toLocationString().endsWith(dir.toString())), files::toString);
            }
        }

    @Test
    void exclusiveSearchesOnlyTheGivenDirectory() throws IOException
        {
        writeProperties("network.properties", "port=1234\n");
        Main.ConfigContext ctx = context("acme:shop:network", options(null, null, Collections.singletonList("HOST:"+dir), true));
        ctx.validate(true, false);
        try (ConfigFactory factory = ctx.createBuilder().build())
            {
            assertEquals("1234", factory.getConfig("network").getString("port"));
            List<ConfigLocation> files = fileLocations(factory);
            assertEquals(1, files.size(), files::toString);
            assertEquals(ConfigScope.HOST, files.get(0).getScope());
            assertTrue(factory.getSearchList().stream().noneMatch(l->l.toLocationString().contains(":JAR:") || l.toLocationString().contains("envvar")),
                    "no other storage in exclusive mode: "+factory.getSearchList());
            }
        }

    // --- a file in place of the shortened syntax ---

    @Test
    void fileNamesDirectoryAndConfigurationAndIsExclusive() throws IOException
        {
        Path file = writeProperties("network.properties", "port=1234\nhost=example\n");
        Main.ConfigContext ctx = context(file.toString()+"@host", options(null, null, null, false));
        assertEquals("network", ctx.configName);
        assertEquals("host", ctx.key);
        assertTrue(ctx.exclusive);
        assertEquals(file.toAbsolutePath().normalize(), ctx.file);
        ctx.validate(true, true);
        try (ConfigFactory factory = ctx.createBuilder().build())
            {
            assertEquals("example", factory.getConfig(ctx.configName).getString(ctx.key));
            assertEquals(1, fileLocations(factory).size(), ()->fileLocations(factory).toString());
            }
        }

    @Test
    void textThatIsNoExistingFileIsShortenedSyntax()
        {
        Main.ConfigContext ctx = context(dir.resolve("missing.properties").toString(), options("acme", "shop", null, false));
        assertNull(ctx.file);
        assertFalse(ctx.exclusive);
        }
}
//___EOF___
