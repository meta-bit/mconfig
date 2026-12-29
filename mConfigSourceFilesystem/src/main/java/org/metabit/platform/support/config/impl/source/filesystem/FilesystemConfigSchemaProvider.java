package org.metabit.platform.support.config.impl.source.filesystem;

import org.metabit.platform.support.config.ConfigEvent;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.schema.provider.ConfigSchemaProvider;
import org.metabit.platform.support.config.source.filesystem.FilesystemFeatures;
import org.metabit.platform.support.config.spi.ConfigEventBuilder;
import org.metabit.platform.support.config.spi.EventRecorder;
import org.metabit.platform.support.config.spi.LogSafe;
import org.metabit.platform.support.config.facts.OperatingSystem;
import org.metabit.platform.support.config.facts.PlatformDetection;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

public class FilesystemConfigSchemaProvider implements ConfigSchemaProvider
{

    @Override
    @SuppressWarnings("deprecation") // ALLOW_LOCAL_SCHEMA_OVERRIDE is honoured until its replacement in 0.9.0
    public Map<String, ConfigSchema> discoverSchemas(ConfigFactoryContext ctx)
        {
        if (!ctx.getSettings().getBoolean(ConfigFeature.ALLOW_LOCAL_SCHEMA_OVERRIDE))
            {
            return Collections.emptyMap();
            }

        Map<String, ConfigSchema> discovered = new HashMap<>();
        List<Path> searchPaths = getSearchPaths(ctx);
        String company = normalizeSegment(ctx.getSettings().getString(ConfigFeature.COMPANY_NAME));
        String application = normalizeSegment(ctx.getSettings().getString(ConfigFeature.APPLICATION_NAME));

        for (Path path : searchPaths)
            {
            for (Path dir : getSchemaDirectories(path, company, application))
                {
                if (Files.isDirectory(dir))
                    {
                    File[] files = dir.toFile().listFiles((d, name)->name.endsWith(".mconfig-schema.json"));
                    if (files != null)
                        {
                        for (File file : files)
                            {
                            try
                                {
                                String json = readSchemaFile(file.toPath(), ctx);
                                if (json == null)
                                    { continue; } // refused and reported
                                Map<String, ConfigSchema> schemas = ConfigSchema.fromJSON(json, ctx);
                                String configName = extractConfigName(file.getName());

                                if (schemas.containsKey(""))
                                    {
                                    discovered.put(configName, schemas.get(""));
                                    }
                                else
                                    {
                                    discovered.putAll(schemas);
                                    }
                                }
                            catch (Exception e)
                                {
                                ctx.getLogger().error("Failed to load schema from "+LogSafe.text(file.getAbsolutePath()), e);
                                }
                            }
                        }
                    }
                }
            }
        return discovered;
        }

    /**
     * reads a schema file under the same rules as configuration files (MLIB-181): regular files only, at most
     * {@link FilesystemFeatures#MAX_SIZE} bytes, decoded strictly as UTF-8 (JSON's encoding; before 0.9.0 the
     * platform charset was used).
     *
     * @return the text, or null if the file was refused (reported with a WARNING and an event)
     * @throws IOException if the file cannot be read
     */
    static String readSchemaFile(Path path, ConfigFactoryContext ctx) throws IOException
        {
        Integer configured = ctx.getSettings().getInteger(FilesystemFeatures.MAX_SIZE);
        long max = (configured != null) ? configured : ((Number) FilesystemFeatures.MAX_SIZE.getDefaultValue()).longValue();
        try
            {
            return readSchemaFile(path, max);
            }
        catch (SchemaFileRefusedException e)
            {
            refuse(path, ctx, e.getDetailCode(), e.getReason());
            return null;
            }
        }

    /**
     * reads a schema file under the rules mConfig applies at run time (MLIB-181): regular files only, at most
     * {@code maxBytes} bytes, decoded strictly as UTF-8. For tools that check schema files the way mConfig would
     * read them ({@code mconfig schema check}).
     * <p>
     * API stability: <b>evolving</b>; this package is internal to mConfig's own modules.
     *
     * @param path     the file
     * @param maxBytes the size limit, normally {@link FilesystemFeatures#MAX_SIZE}
     * @return the text of the file
     * @throws SchemaFileRefusedException if mConfig would refuse the file; it says why
     * @throws IOException                if the file cannot be read
     * @since 0.9.1
     */
    public static String readSchemaFile(Path path, long maxBytes) throws IOException, SchemaFileRefusedException
        {
        if (!Files.isRegularFile(path))
            {
            throw new SchemaFileRefusedException("FS_DISCOVERY_NOT_REGULAR_FILE", "not a regular file (a FIFO, socket or device); skipped");
            }
        byte[] bytes;
        try (BoundedInputStream in = new BoundedInputStream(Files.newInputStream(path), maxBytes))
            {
            bytes = in.readAllBytes();
            }
        catch (BoundedInputStream.LimitExceededException e)
            {
            throw new SchemaFileRefusedException("FS_DISCOVERY_FILE_TOO_LARGE", "larger than "+FilesystemFeatures.MAX_SIZE.name()+" ("+maxBytes+" bytes); refused as a whole");
            }
        try
            {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
            }
        catch (CharacterCodingException e)
            {
            throw new SchemaFileRefusedException("FS_DISCOVERY_INVALID_ENCODING", "is not valid UTF-8; skipped");
            }
        }

    /**
     * a schema file mConfig does not read at all (not a regular file, too large, not UTF-8).
     *
     * @since 0.9.1
     */
    public static final class SchemaFileRefusedException extends Exception
    {
        private static final long   serialVersionUID = 1L;
        private final        String detailCode;
        private final        String reason;

        SchemaFileRefusedException(String detailCode, String reason)
            {
            super(reason);
            this.detailCode = detailCode;
            this.reason = reason;
            }

        /** @return the detail code of the event mConfig records for it at run time */
        public String getDetailCode() { return detailCode; }

        /** @return why the file is refused, without its name */
        public String getReason() { return reason; }
    }

    private static void refuse(Path path, ConfigFactoryContext ctx, String detailCode, String reason)
        {
        String message = "schema file \""+LogSafe.text(path.toAbsolutePath())+"\" "+reason;
        if (ctx.getLogger() != null)
            { ctx.getLogger().warn(message); }
        EventRecorder.record(ConfigEventBuilder.create()
                .severity(ConfigEvent.Severity.WARNING)
                .domain(ConfigEvent.Domain.DISCOVERY)
                .kind(ConfigEvent.Kind.SOURCE_UNAVAILABLE) // a failure, kept at the default event level
                .detailCode(detailCode)
                .message(message)
                .remediation(ConfigEvent.Remediation.NONE)
                .build(), ctx);
        }

    private List<Path> getSearchPaths(ConfigFactoryContext ctx)
        {
        List<Path> paths = new ArrayList<>();

        // Custom directory from features
        String customDir = ctx.getSettings().getString(ConfigFeature.LOCAL_SCHEMA_DIRECTORY);
        if (customDir != null)
            {
            paths.add(Paths.get(customDir));
            }

        // Standard OS-specific locations
        OperatingSystem os = PlatformDetection.operatingSystem();
        if (os == OperatingSystem.WINDOWS)
            {
            String appData = System.getenv("APPDATA");
            if (appData != null) paths.add(Paths.get(appData, "mconfig", "schemas"));
            String programData = System.getenv("PROGRAMDATA");
            if (programData != null) paths.add(Paths.get(programData, "mconfig", "schemas"));
            }
        else
            {
            // Linux/Unix/Mac
            String home = System.getProperty("user.home");
            if (home != null) paths.add(Paths.get(home, ".config", "mconfig", "schemas"));
            paths.add(Paths.get("/etc/mconfig/schemas"));
            paths.add(Paths.get("/usr/local/share/mconfig/schemas"));
            }
        return paths;
        }

    private List<Path> getSchemaDirectories(Path root, String company, String application)
        {
        if (application == null)
            {
            return Collections.emptyList();
            }

        LinkedHashSet<Path> dirs = new LinkedHashSet<>();
        if (company != null)
            {
            dirs.add(root.resolve(company).resolve(application));
            }
        dirs.add(root.resolve(application));
        return new ArrayList<>(dirs);
        }

    private String extractConfigName(String filename)
        {
        if (filename.endsWith(".mconfig-schema.json"))
            {
            return filename.substring(0, filename.length()-".mconfig-schema.json".length());
            }
        return filename;
        }

    private String normalizeSegment(String value)
        {
        if (value == null)
            {
            return null;
            }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
        }
}
