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

    // --- --secrets-dir (MLIB-204) ---

    @Test
    void secretsDirBecomesAbsoluteKeepingScopeConfigAndPrefix()
        {
        String sep = java.io.File.separator;
        String abs = Path.of("run").toAbsolutePath().toString();
        assertEquals(abs, Main.ConfigContext.absoluteSecretsDir("run"));
        assertEquals("HOST:"+abs, Main.ConfigContext.absoluteSecretsDir("host:run"));
        assertEquals("admin="+abs, Main.ConfigContext.absoluteSecretsDir("admin=run"));
        assertEquals("USER:admin="+abs+sep+"admin_*", Main.ConfigContext.absoluteSecretsDir("USER:admin=run/admin_*"));
        String data = Path.of("/data/a=b").toAbsolutePath().toString();
        assertEquals(data, Main.ConfigContext.absoluteSecretsDir("/data/a=b"), "/data/a=b is a directory");
        assertThrows(IllegalArgumentException.class, ()->Main.ConfigContext.absoluteSecretsDir("HSOT:/run/secrets"));
        assertThrows(IllegalArgumentException.class, ()->Main.ConfigContext.absoluteSecretsDir("/run/secrets/admin_*"), "prefix without CONFIG=");
        assertThrows(IllegalArgumentException.class, ()->Main.ConfigContext.absoluteSecretsDir("admin=/run/se*crets/a_*"), "'*' not trailing");
        assertEquals("admin="+Path.of("/").toAbsolutePath()+"admin_*", Main.ConfigContext.absoluteSecretsDir("admin=/admin_*"), "root keeps its separator");
        }

    @Test
    void resolvedDirectoryIsReportedOnlyWhenItDiffersFromTheGivenOne()
        {
        List<String> notes = new java.util.ArrayList<>();
        String up = Path.of("/run/x/../secrets").toAbsolutePath().normalize().toString();
        assertEquals("admin="+up, Main.ConfigContext.absoluteSecretsDir("admin=/run/x/../secrets", notes::add));
        assertEquals(1, notes.size(), notes::toString);
        assertTrue(notes.get(0).contains("--secrets-dir \"admin=/run/x/../secrets\"") && notes.get(0).endsWith(up), notes.get(0));

        notes.clear();
        Object[] scoped = Main.ConfigContext.splitScopedPath("HOST:conf", notes::add);
        assertEquals(1, notes.size(), "a relative directory is reported: "+notes);
        assertTrue(notes.get(0).startsWith("Note: -P \"HOST:conf\"") && notes.get(0).endsWith((String) scoped[1]), notes.get(0));

        notes.clear();
        String abs = dir.toAbsolutePath().normalize().toString();
        Main.ConfigContext.absoluteSecretsDir(abs, notes::add);
        Main.ConfigContext.splitScopedPath(abs, notes::add);
        Main.ConfigContext.absoluteSecretsDir("admin="+abs+java.io.File.separator+"admin_*", notes::add);
        assertTrue(notes.isEmpty(), "an absolute, normalized directory needs no note: "+notes);
        }

    /** the shell environment is outside data: MCONFIG_ADDITIONAL_*_DIRECTORIES get the -P treatment (since 0.9.2) */
    @Test
    void environmentDirectoriesAreTreatedAsPathOptions()
        {
        List<String> notes = new java.util.ArrayList<>();
        String abs = dir.toAbsolutePath().normalize().toString();
        String up = dir.resolve("x").resolve("..").toAbsolutePath().toString();
        List<String> entries = Main.ConfigContext.environmentDirectories(Main.ConfigContext.USER_DIRS_VARIABLE,
                "conf, ,HOST:"+up+",,"+abs, notes::add);
        assertEquals(List.of(Path.of("conf").toAbsolutePath().normalize().toString(), "HOST:"+abs, abs), entries,
                "relative made absolute, .. resolved, scope kept, empty entries skipped (an empty path is the working directory)");
        assertEquals(2, notes.size(), notes::toString);
        assertTrue(notes.get(0).startsWith("Note: $MCONFIG_ADDITIONAL_USER_DIRECTORIES \"conf\""), notes.get(0));
        assertTrue(notes.get(1).contains("\"HOST:"+up+"\"") && notes.get(1).endsWith(abs), notes.get(1));

        assertTrue(Main.ConfigContext.environmentDirectories(Main.ConfigContext.RUNTIME_DIRS_VARIABLE, null, notes::add).isEmpty());
        assertThrows(IllegalArgumentException.class,
                () -> Main.ConfigContext.environmentDirectories(Main.ConfigContext.RUNTIME_DIRS_VARIABLE, "HSOT:"+abs, null),
                "an unknown scope name is refused, as for -P");
        }

    @Test
    void exclusiveWithOnlyASecretsDirIsAccepted() throws IOException
        {
        Files.createDirectories(dir.resolve("network"));
        Files.write(dir.resolve("network/password"), "pw\n".getBytes(StandardCharsets.UTF_8));
        CommonOptions opts = options(null, null, null, true);
        opts.secretsDirs = Collections.singletonList(dir.toString());
        Main.ConfigContext ctx = context("acme:shop:network", opts);
        ctx.validate(true, false);
        try (ConfigFactory factory = ctx.createBuilder().build())
            {
            assertEquals("pw", factory.getConfig("network").getString("password"));
            assertTrue(factory.getSearchList().stream().anyMatch(l->l.toLocationString().contains(":declared-secrets:")), factory.getSearchList()::toString);
            assertTrue(factory.getSearchList().stream().noneMatch(l->l.toLocationString().contains(":files:")
                            || l.toLocationString().contains(":JAR:") || l.toLocationString().contains("envvar")),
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
