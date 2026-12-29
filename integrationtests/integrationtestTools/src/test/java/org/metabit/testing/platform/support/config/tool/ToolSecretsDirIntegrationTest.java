package org.metabit.testing.platform.support.config.tool;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.tool.Main;
import picocli.CommandLine;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-204 D9: {@code --secrets-dir} declares a secret directory for one CLI call. {@code show} redacts its values,
 * {@code get --reveal} shows one, {@code search-paths} lists the directory, also when it is missing.
 */
class ToolSecretsDirIntegrationTest
{
    private static final String COMPANY  = "secretco";
    private static final String APP      = "secretdirapp";
    private static final String PASSWORD = "c0mpose-s3cret";
    private static final String MARKER   = "[REDACTED]";

    @TempDir
    Path tempDir;

    private Path runSecrets;

    @BeforeEach
    void setUp() throws IOException
        {
        // as Docker Compose mounts them: /run/secrets/<name>, flat
        runSecrets = Files.createDirectories(tempDir.resolve("run-secrets"));
        Files.write(runSecrets.resolve("admin_password"), (PASSWORD+"\n").getBytes(StandardCharsets.UTF_8));
        Files.write(runSecrets.resolve("db_password"), "other".getBytes(StandardCharsets.UTF_8));
        Path conf = Files.createDirectories(tempDir.resolve("conf"));
        Files.write(conf.resolve("admin.properties"), "user=root\npassword=fromFile\n".getBytes(StandardCharsets.UTF_8));
        System.setProperty("TESTMODE_DIRECTORIES", "HOST:"+conf);
        }

    @AfterEach
    void tearDown()
        {
        System.clearProperty("TESTMODE_DIRECTORIES");
        }

    private String secretsDir()
        {
        return "admin="+runSecrets.resolve("admin_*");
        }

    @Test
    void showRedactsTheSecretAndNamesItsLocation()
        {
        for (String format : new String[]{"HUMAN", "JSON", "YAML", "CSV"})
            {
            String out = run("show", "-c", COMPANY, "-a", APP, "-C", "admin", "--secrets-dir", secretsDir(), "-v", "-f", format);
            assertFalse(out.contains(PASSWORD), format+": secret value printed: "+out);
            assertFalse(out.contains("fromFile"), format+": the HOST file's value must be hidden by the secret: "+out);
            assertTrue(out.contains(MARKER), format+": marker missing: "+out);
            assertTrue(out.contains("root"), format+": non-secret value from the file missing: "+out);
            }
        String verbose = run("get", "-c", COMPANY, "-a", APP, "-C", "admin", "-K", "password", "--secrets-dir", secretsDir(), "-v");
        assertTrue(verbose.contains("declared-secrets") && verbose.contains("SESSION"), "location and scope stay visible: "+verbose);
        }

    @Test
    void getRevealShowsTheSingleValue()
        {
        String out = run("get", "-c", COMPANY, "-a", APP, "-C", "admin", "-K", "password", "--secrets-dir", secretsDir(), "--reveal");
        assertTrue(out.contains(PASSWORD), "--reveal must show the value: "+out);
        }

    @Test
    void searchPathsListsTheDirectoryAndAMissingOne()
        {
        String missing = tempDir.resolve("not-there").toString();
        String out = run("search-paths", "-c", COMPANY, "-a", APP, "--secrets-dir", secretsDir(), "--secrets-dir", missing);
        assertTrue(out.contains("declared-secrets") && out.contains("admin_*") && out.contains("(config admin)"), out);
        assertTrue(out.contains(missing) && out.contains("(declared, not used: missing or unreadable)"), out);
        }

    /* runs the CLI and returns stdout and stderr combined */
    private String run(String... args)
        {
        PrintStream oldOut = System.out;
        PrintStream oldErr = System.err;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        PrintStream capture = new PrintStream(buffer, true, StandardCharsets.UTF_8);
        try
            {
            System.setOut(capture);
            System.setErr(capture);
            CommandLine cmd = new CommandLine(new Main());
            cmd.setCaseInsensitiveEnumValuesAllowed(true);
            int exit = cmd.execute(args);
            capture.flush();
            String out = buffer.toString(StandardCharsets.UTF_8);
            assertEquals(0, exit, "command failed: "+String.join(" ", args)+"\n"+out);
            return out;
            }
        finally
            {
            System.setOut(oldOut);
            System.setErr(oldErr);
            }
        }
}
//___EOF___
