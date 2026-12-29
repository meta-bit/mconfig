package org.metabit.testing.platform.support.config.test.formats;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.metabit.platform.support.config.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * a configuration file nested thousands of levels deep (outside data: anyone who can write into a search location) is
 * a parse problem for every format: reported, the file is not read, the factory works. Never a
 * {@link StackOverflowError} reaching the application. The hand-written TOML parser has its own limit since 0.9.2; the
 * Jackson and SnakeYAML based formats rely on their libraries' limits, which this test confirms. Runs on a thread with
 * the default stack size.
 */
public class DeepNestingFormatsTest
{
    @TempDir Path dir;

    private static String arrays(int n)
        {
        StringBuilder sb = new StringBuilder(2*n);
        for (int i = 0; i < n; i++) { sb.append('['); }
        for (int i = 0; i < n; i++) { sb.append(']'); }
        return sb.toString();
        }

    @ParameterizedTest
    @CsvSource({
            "JSONwithJackson,   app.json, 5000",
            "JSONwithJackson,   app.json, 65000",
            "YAMLwithJackson,   app.yaml, 5000",
            "YAMLwithJackson,   app.yaml, 65000",
            "YAMLwithSnakeYAML, app.yaml, 5000",
            "YAMLwithSnakeYAML, app.yaml, 65000",
            "TOML,              app.toml, 5000",
            "TOML,              app.toml, 65000",
            "TOMLwithJackson,   app.toml, 5000",
            "TOMLwithJackson,   app.toml, 65000"})
    void deepFileIsAParseProblem(String format, String fileName, int depth) throws Exception
        {
        String content;
        if (fileName.endsWith(".json"))
            { content = "{\"early\": \"value\", \"x\": "+arrays(depth)+"}"; }
        else if (fileName.endsWith(".yaml"))
            { content = "early: value\nx: "+arrays(depth)+"\n"; }
        else
            { content = "early = \"value\"\nx = "+arrays(depth)+"\n"; }
        Files.write(dir.resolve(fileName), content.getBytes(StandardCharsets.UTF_8));

        AtomicReference<Object> result = new AtomicReference<>();
        Thread t = new Thread(null, () ->
            {
            try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "DeepIT")
                    .setFeature(ConfigFeature.TEST_MODE, true)
                    .setFeature(ConfigFeature.TESTMODE_DIRECTORIES, List.of("USER:" + dir.toAbsolutePath()))
                    .setFeature(ConfigFeature.FILE_FORMAT_READING_PRIORITIES, List.of(format))
                    .setFeature(ConfigFeature.FILE_FORMAT_READING_ALLOW_ALL_FORMATS, false)
                    .setFeature(ConfigFeature.EVENTS_DETAIL_LEVEL, "NORMAL")
                    .build())
                {
                Configuration cfg = factory.getConfig("app");
                boolean early = cfg.getConfigEntryFromFullKey("early", null) != null;
                boolean reported = factory.getEvents().stream()
                        .anyMatch(e -> e.getDetailCode() != null && e.getDetailCode().endsWith("_PARSE_FAILED"));
                result.set("early="+early+", reported="+reported);
                }
            catch (Throwable e)
                { result.set(e); }
            }, "deep-"+format, 0); // 0: the default stack size
        t.start();
        t.join();
        assertEquals("early=false, reported=true", String.valueOf(result.get()), format+", "+depth+" levels");
        }
}
//___EOF___
