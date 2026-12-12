package org.metabit.platform.support.config.impl.format.javaproperties;

import org.metabit.platform.support.config.ConfigCheckedException;
import org.metabit.platform.support.config.ConfigEvent;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.ConfigParseException;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.interfaces.ConfigFileFormatInterface;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public class FileJavaPropertiesFormat implements ConfigFileFormatInterface
{
    private ConfigLoggingInterface logger;
    private FactorySettings  settings;

    @Override
    public String getFormatID()
        {
        return "properties";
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
        return List.of(".properties");
        }

    /**
     * @param inputStream the input stream to read Java properties from
     * @param location the layer's own location, made by the storage
     * @return the configuration layer instance
     */
    @Override
    public ConfigLayerInterface readStream(InputStream inputStream, ConfigStorageLocation location)
            throws ConfigParseException
        {
        JavaPropertiesConfigLayer instance = new JavaPropertiesConfigLayer(settings, location, this);
        try
            {
            instance.load(new BufferedReader(new InputStreamReader(inputStream, java.nio.charset.StandardCharsets.UTF_8)));
            }
        catch (IOException|RuntimeException ex)
            {
            throw readFailure(ex);
            }
        return instance;
        }

    /** Java properties accept almost any content; reading fails on I/O or a malformed escape (e.g. "\\u" sequence). */
    private ConfigParseException readFailure(Exception ex)
        {
        boolean io = ex instanceof IOException;
        return ConfigParseException.builder(getFormatID(), io ? "could not read" : "not valid Java properties")
                .parserCause(ex)
                .event(ConfigEvent.Kind.FAILED_GENERIC, io ? "PROPERTIES_READ_FAILED" : "PROPERTIES_PARSE_FAILED")
                .remediation(io ? ConfigEvent.Remediation.CHECK_PERMISSIONS : ConfigEvent.Remediation.FIX_SYNTAX,
                        io ? "Check that the content is readable." : "Fix invalid escape sequences.")
                .build();
        }

    /**
     * @param fileWithPath the path to the file to create
     * @param location the location of the configuration
     * @return the configuration layer instance
     */
    @Override
    public ConfigLayerInterface createFile(Path fileWithPath, ConfigStorageLocation location)
        {
        try
            {
            Path fileInstance = Files.createFile(fileWithPath);
            if (! fileInstance.toFile().canWrite())
                {
                logger.error("freshly created file not writeable?!");
                return null;
                }
            JavaPropertiesConfigLayer instance = new JavaPropertiesConfigLayer(settings, location.child(this, fileInstance), this);
            // nothing to load() / read from freshly created file.
            return instance;
            }
        catch (IOException e)
            {
            logger.error("config creation failed at filesystem level",e);
            return null;
            }
        }

    @Override
    public void writeFile(ConfigLayerInterface layer) throws ConfigCheckedException
        {
        if (layer instanceof JavaPropertiesConfigLayer)
            {
            JavaPropertiesConfigLayer propsLayer = (JavaPropertiesConfigLayer) layer;
            writeProperties(propsLayer);
            }
        else
            {
            throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.INVALID_USE);
            }
        }

    public void writeProperties(JavaPropertiesConfigLayer layer) throws ConfigCheckedException
        {
        try
            {
            Path path = (Path) layer.getLocation().getHandle();
            try (BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(path.toFile()), java.nio.charset.StandardCharsets.UTF_8)))
                {
                for (String comment : layer.internalGetGlobalHeaderComments())
                    {
                    writer.write(comment);
                    writer.newLine();
                    }
                if (!layer.internalGetGlobalHeaderComments().isEmpty())
                    {
                    writer.newLine();
                    }
                for (String key : layer.internalGetOrdered().keySet())
                    {
                    List<String> comments = layer.internalGetLeadingComments().get(key);
                    if (comments != null)
                        {
                        for (String comment : comments)
                            {
                            writer.write(comment);
                            writer.newLine();
                            }
                        }
                    String value = layer.internalGetOrdered().get(key);
                    writer.write(escapeKey(key));
                    writer.write("=");
                    writer.write(escapeValue(value));
                    writer.newLine();
                    }
                for (String comment : layer.internalGetTrailingComments())
                    {
                    writer.write(comment);
                    writer.newLine();
                    }
                }
            }
        catch (IOException ex)
            {
            throw new ConfigCheckedException(ex);
            }
        }

    private String escapeKey(String key)
        {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < key.length(); i++)
            {
            char ch = key.charAt(i);
            switch (ch)
                {
                case ' ':
                case '\\':
                case '=':
                case ':':
                case '#':
                case '!':
                    sb.append('\\').append(ch);
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\f':
                    sb.append("\\f");
                    break;
                default:
                    sb.append(ch);
                    break;
                }
            }
        return sb.toString();
        }

    private String escapeValue(String value)
        {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < value.length(); i++)
            {
            char ch = value.charAt(i);
            switch (ch)
                {
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\f':
                    sb.append("\\f");
                    break;
                case ' ':
                    if (i == 0)
                        {
                        sb.append("\\ ");
                        break;
                        }
                    sb.append(' ');
                    break;
                default:
                    sb.append(ch);
                    break;
                }
            }
        return sb.toString();
        }
}
