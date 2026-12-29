package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.source.filesystem.FilesystemFeatures;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A watched file that breaks on re-read (MLIB-206 item 1). Realistic input: an INI file at RUNTIME scope over a
 * USER file, rewritten while the program runs, read on use as a request handler would.
 * <p>
 * <b>Records the behaviour as of 0.9.2</b>; the rule for broken input is decided for the 0.9.4 contracts. When it
 * changes, change these assertions with it:
 * <ul>
 * <li>a file that no longer parses loses its layer: the lower scope's values apply to all its keys, with a WARNING
 * and an event (remote storages keep their last values instead, since 0.9.1);</li>
 * <li>an emptied file (an editor between truncating and writing) is a valid, empty layer: the lower values apply,
 * without a message;</li>
 * <li>a value that fails validation falls back to the lower value for that key only, reported
 * ({@code ON_INVALID: FALLBACK}, documented);</li>
 * <li>the next valid write restores the values.</li>
 * </ul>
 */
class ReloadWithBrokenInputTest
{
    private static final String GOOD  = "name = \"upper\"\nother = \"upper\"\n";
    private static final String LOWER = "name = \"lower\"\nother = \"lower\"\n";

    @Test
    void aFileThatNoLongerParsesLosesItsLayerReported() throws Exception
        {
        try (Setup s = new Setup())
            {
            s.write("name = \"unterminated\nother = \n");
            assertEquals("lower", s.awaitName(v -> v.equals("lower")), "the lower scope takes over");
            assertEquals("lower", s.cfg.getString("other"), "for every key of the broken file");
            assertTrue(s.factory.getEvents().stream().anyMatch(e -> (e.getSeverity() == ConfigEvent.Severity.WARNING)
                            && e.getMessage().contains("could not parse")),
                    "the parse failure is reported: "+s.factory.getEvents());
            s.write(GOOD.replace("upper", "fixed"));
            assertEquals("fixed", s.awaitName(v -> v.equals("fixed")), "a valid write restores the values");
            }
        }

    @Test
    void anEmptiedFileIsAnEmptyLayer() throws Exception
        {
        try (Setup s = new Setup())
            {
            s.write("");
            assertEquals("lower", s.awaitName(v -> v.equals("lower")));
            assertEquals("lower", s.cfg.getString("other"));
            s.write(GOOD.replace("upper", "fixed"));
            assertEquals("fixed", s.awaitName(v -> v.equals("fixed")));
            }
        }

    @Test
    void anInvalidValueFallsBackForItsKeyOnlyReported() throws Exception
        {
        try (Setup s = new Setup())
            {
            s.write("name = \"bad1\"\nother = \"upper2\"\n");
            assertEquals("lower", s.awaitName(v -> v.equals("lower")), "the rejected key falls back");
            assertEquals("upper2", s.cfg.getString("other"), "the file's other keys stay");
            assertTrue(s.cfg.getEvents().stream().anyMatch(e -> e.getKind() == ConfigEvent.Kind.VALUE_REJECTED),
                    "the rejection is reported: "+s.cfg.getEvents());
            s.write(GOOD.replace("upper", "fixed"));
            assertEquals("fixed", s.awaitName(v -> v.equals("fixed")));
            }
        }

    /** a RUNTIME file over a USER file, checked for changes on read */
    private static final class Setup implements AutoCloseable
        {
        final Path upperFile;
        final ConfigFactory factory;
        final Configuration cfg;

        Setup() throws Exception
            {
            Path runtimeDir = Files.createTempDirectory("reloadRuntime_");
            Path userDir = Files.createTempDirectory("reloadUser_");
            upperFile = runtimeDir.resolve("reload.ini");
            Files.write(upperFile, GOOD.getBytes(StandardCharsets.UTF_8));
            Files.write(userDir.resolve("reload.ini"), LOWER.getBytes(StandardCharsets.UTF_8));
            factory = ConfigFactoryBuilder.create("metabit", "reloadBrokenTest")
                    .setFeature(FilesystemFeatures.ADDITIONAL_RUNTIME_DIRECTORIES, List.of(runtimeDir.toAbsolutePath().toString()))
                    .setFeature(FilesystemFeatures.ADDITIONAL_USER_DIRECTORIES, List.of(userDir.toAbsolutePath().toString()))
                    .setFeature(ConfigFeature.UPDATE_CHECK_FREQUENCY_MS, 0)
                    .build();
            cfg = factory.getConfig("reload");
            assertEquals("upper", cfg.getString("name"));
            }

        void write(String content) throws Exception
            {
            Files.write(upperFile, content.getBytes(StandardCharsets.UTF_8));
            }

        /* the watch service reports a change shortly after the write; reads check for it */
        String awaitName(Predicate<String> expected) throws InterruptedException
            {
            String seen = cfg.getString("name");
            long deadline = System.currentTimeMillis()+10_000;
            while (!expected.test(seen) && System.currentTimeMillis() < deadline)
                {
                Thread.sleep(50);
                seen = cfg.getString("name");
                }
            return seen;
            }

        @Override
        public void close()
            { factory.close(); }
        }
}
//___EOF___
