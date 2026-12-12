package org.metabit.platform.support.config.impl.format.ini;

import org.metabit.platform.support.config.ConfigCheckedException;
import org.metabit.platform.support.config.ConfigEvent;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.ConfigParseException;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.spi.LogSafe;
import org.metabit.platform.support.config.interfaces.ConfigFileFormatInterface;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * INI file format implementation without external dependencies.
 * Files are read and written as UTF-8, whatever the platform's default charset; a leading byte order mark is ignored.
 */
public class INIFileFormat implements ConfigFileFormatInterface
{
    private ConfigLoggingInterface logger;
    private FactorySettings  settings;

    @Override
    public String getFormatID()
        {
        return "INI";
        }

    @Override
    public boolean testComponent(FactorySettings configFactorySettings, ConfigLoggingInterface logger)
        {
        this.logger = logger;
        this.settings = configFactorySettings;
        return true;
        }

    @Override
    public List<String> getFilenameExtensions()
        {
        return List.of(".ini");
        }

    @Override
    public ConfigLayerInterface readStream(InputStream inputStream, ConfigStorageLocation location)
            throws ConfigParseException
        {
        INIConfigLayer instance = new INIConfigLayer(settings, location, this);
        // a decoder that reports malformed UTF-8 instead of replacing it, as Files.newBufferedReader does
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8.newDecoder())))
            {
            instance.load(reader);
            }
        catch (IOException ex)
            {
            throw readFailure(ex);
            }
        return instance;
        }

    /** I/O failure while reading; malformed lines are reported by {@link INIConfigLayer#load(BufferedReader)}. */
    private ConfigParseException readFailure(IOException ex)
        {
        return ConfigParseException.builder(getFormatID(), "could not read")
                .parserCause(ex)
                .event(ConfigEvent.Kind.FAILED_GENERIC, "INI_READ_FAILED")
                .remediation(ConfigEvent.Remediation.CHECK_PERMISSIONS, "Check that the content is readable.")
                .build();
        }

    @Override
    public ConfigLayerInterface createFile(Path fileWithPath, ConfigStorageLocation location)
        {
        try
            {
            Files.createFile(fileWithPath);
            return new INIConfigLayer(settings, location.child(this, fileWithPath), this);
            }
        catch (IOException e)
            {
            logger.error("config creation failed at filesystem level: " + LogSafe.text(fileWithPath), e);
            return null;
            }
        }

    @Override
    public void writeFile(ConfigLayerInterface layer) throws ConfigCheckedException
        {
        if (layer instanceof INIConfigLayer)
            {
            INIConfigLayer iniLayer = (INIConfigLayer) layer;
            writeINI(iniLayer);
            }
        else
            {
            throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.INVALID_USE);
            }
        }

    public void writeINI(INIConfigLayer layer) throws ConfigCheckedException
        {
        Path path = (Path) layer.getLocation().getHandle();
        Map<String, Map<String, String>> data = layer.getData();
        try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8))
            {
            // Global header comments
            for (String comment : layer.getGlobalHeaderComments())
                {
                writer.write(comment);
                writer.newLine();
                }
            if (!layer.getGlobalHeaderComments().isEmpty())
                {
                writer.newLine();
                }

            // First pass: write top-level (empty section) keys, if present
            Map<String, String> rootSection = data.get("");
            if (rootSection != null)
                {
                List<String> rootLeading = layer.getSectionLeadingComments("");
                if (rootLeading != null)
                    {
                    for (String c : rootLeading)
                        {
                        writer.write(c);
                        writer.newLine();
                        }
                    }
                // No header for empty section
                for (Map.Entry<String, String> entry : rootSection.entrySet())
                    {
                    List<String> keyLeading = layer.getKeyLeadingComments("", entry.getKey());
                    if (keyLeading != null)
                        {
                        for (String c : keyLeading)
                            {
                            writer.write(c);
                            writer.newLine();
                            }
                        }
                    writer.write(entry.getKey() + "=" + IniValues.format(entry.getValue() == null ? "" : entry.getValue()));
                    String inlineComment = layer.getKeyInlineComment("", entry.getKey());
                    if (inlineComment != null)
                        {
                        writer.write(" " + inlineComment);
                        }
                    writer.newLine();
                    }
                writer.newLine();
                }

            // Second pass: write all named sections in insertion order
            for (Map.Entry<String, Map<String, String>> sectionEntry : data.entrySet())
                {
                String sectionName = sectionEntry.getKey();
                if (sectionName.isEmpty())
                    {
                    continue; // already emitted
                    }
                List<String> sectionLeading = layer.getSectionLeadingComments(sectionName);
                if (sectionLeading != null)
                    {
                    for (String comment : sectionLeading)
                        {
                        writer.write(comment);
                        writer.newLine();
                        }
                    }
                writer.write("[" + sectionName + "]");
                String sectionInline = layer.getSectionInlineComment(sectionName);
                if (sectionInline != null)
                    {
                    writer.write(" " + sectionInline);
                    }
                writer.newLine();

                for (Map.Entry<String, String> entry : sectionEntry.getValue().entrySet())
                    {
                    List<String> keyLeading = layer.getKeyLeadingComments(sectionName, entry.getKey());
                    if (keyLeading != null)
                        {
                        for (String comment : keyLeading)
                            {
                            writer.write(comment);
                            writer.newLine();
                            }
                        }
                    writer.write(entry.getKey() + "=" + IniValues.format(entry.getValue() == null ? "" : entry.getValue()));
                    String inlineComment = layer.getKeyInlineComment(sectionName, entry.getKey());
                    if (inlineComment != null)
                        {
                        writer.write(" " + inlineComment);
                        }
                    writer.newLine();
                    }
                writer.newLine();
                }
            }
        catch (IOException ex)
            {
            throw new ConfigCheckedException(ex);
            }
        }

}
