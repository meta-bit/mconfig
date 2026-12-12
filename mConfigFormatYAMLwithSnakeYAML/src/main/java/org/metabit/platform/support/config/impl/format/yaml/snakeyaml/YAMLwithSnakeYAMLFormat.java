package org.metabit.platform.support.config.impl.format.yaml.snakeyaml;

import org.metabit.platform.support.config.ConfigCheckedException;
import org.metabit.platform.support.config.ConfigEvent;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.ConfigParseException;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.interfaces.ConfigFileFormatInterface;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.reader.UnicodeReader;
import org.yaml.snakeyaml.emitter.Emitter;
import org.yaml.snakeyaml.error.Mark;
import org.yaml.snakeyaml.error.MarkedYAMLException;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.representer.Representer;
import org.yaml.snakeyaml.resolver.Resolver;
import org.yaml.snakeyaml.serializer.Serializer;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The YAMLwithSnakeYAMLFormat class is an implementation of the ConfigFileFormatInterface
 * which facilitates the handling of configuration files in YAML format. This class
 * provides methods to read, write, and validate YAML configuration files leveraging the SnakeYAML library.
 */
public class YAMLwithSnakeYAMLFormat implements ConfigFileFormatInterface
{
    private ConfigLoggingInterface logger;
    private FactorySettings  settings;

    @Override
    public String getFormatID()
        {
        return "YAMLwithSnakeYAML";
        }

    /** JSON Pointer (RFC 6901) of the entry in the YAML tree. */
    @Override
    public String fragmentFor(String fullKey)
        { return org.metabit.platform.support.config.spi.UriFragments.jsonPointer(fullKey); }

    @Override
    public List<String> getFilenameExtensions()
        {
        return List.of(".yaml", ".yml");
        }

    @Override
    public boolean testComponent(FactorySettings configFactorySettings, ConfigLoggingInterface configLoggingInterface)
        {
        this.logger = configLoggingInterface;
        this.settings = configFactorySettings;
        return true;
        }

    @Override
    public ConfigLayerInterface readStream(InputStream inputStream, ConfigStorageLocation configLocation)
            throws ConfigParseException
        {
        try
            {
            LoaderOptions loaderOptions = new LoaderOptions();
            loaderOptions.setProcessComments(true);
            // content must never instantiate classes through tags such as !!javax.script...: compose() builds nodes
            // only, SnakeYAML 2 refuses global tags while composing, and SafeConstructor keeps it so if load() is used.
            Yaml yaml = new Yaml(new SafeConstructor(loaderOptions), new Representer(new DumperOptions()), new DumperOptions(), loaderOptions);

            // UnicodeReader: UTF-8 by default, UTF-16/32 by byte order mark; never the platform charset
            Node node = yaml.compose(new UnicodeReader(inputStream));
            if (node == null) // empty content
                {
                return new YAMLSnakeYAMLConfigLayer(settings, logger, configLocation, new LinkedHashMap<>());
                }
            return new YAMLSnakeYAMLConfigLayer(settings, logger, configLocation, node);
            }
        catch (RuntimeException e)
            {
            // SnakeYAML's message carries a snippet of the content; it goes in as parser detail only. No key path.
            ConfigParseException.Builder builder = ConfigParseException.builder(getFormatID(), "not valid YAML")
                    .parserCause(e)
                    .event(ConfigEvent.Kind.FAILED_GENERIC, "YAML_PARSE_FAILED")
                    .remediation(ConfigEvent.Remediation.FIX_SYNTAX, "Fix invalid YAML syntax.");
            if (e instanceof MarkedYAMLException && ((MarkedYAMLException) e).getProblemMark() != null)
                {
                Mark mark = ((MarkedYAMLException) e).getProblemMark();
                builder.position(mark.getLine()+1, mark.getColumn()+1); // SnakeYAML counts from 0
                }
            throw builder.build();
            }
        }

    @Override
    public ConfigLayerInterface createFile(Path fileWithPath, ConfigStorageLocation configLocation)
        {
        try
            {
            Path fileInstance = Files.createFile(fileWithPath);
            if (!fileInstance.toFile().canWrite())
                {
                logger.error("freshly created file not writeable?!");
                return null;
                }
            Map<String, Object> data = new LinkedHashMap<>();
            saveYaml(data, fileInstance);
            return new YAMLSnakeYAMLConfigLayer(settings, logger, configLocation.child(this, fileWithPath), data);
            }
        catch (Exception e)
            {
            throw new RuntimeException(e);
            }
        }

    @Override
    public void writeFile(ConfigLayerInterface layer) throws ConfigCheckedException
        {
        if (layer instanceof YAMLSnakeYAMLConfigLayer)
            {
            YAMLSnakeYAMLConfigLayer yamlLayer = (YAMLSnakeYAMLConfigLayer) layer;
            Path path = (Path) yamlLayer.getLocation().getHandle();
            Object data = yamlLayer.getData();
            try
                {
                saveYaml(data, path);
                }
            catch (Exception ex)
                {
                throw new ConfigCheckedException(ex);
                }
            }
        else
            {
            throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.INVALID_USE);
            }
        }

    private void saveYaml(Object data, Path path) throws IOException
        {
        DumperOptions options = new DumperOptions();
        options.setProcessComments(true);
        if (settings.getBoolean(ConfigFeature.WRITE_CONDENSED_FORMAT))
            {
            options.setDefaultFlowStyle(DumperOptions.FlowStyle.FLOW);
            }
        else
            {
            options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
            options.setPrettyFlow(true);
            }
        
        try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8))
            {
            if (data instanceof Node)
                {
                Serializer serializer = new Serializer(new Emitter(writer, options), new Resolver(), options, null);
                serializer.open();
                serializer.serialize((Node) data);
                serializer.close();
                }
            else
                {
                LoaderOptions loaderOptions = new LoaderOptions();
                loaderOptions.setProcessComments(true);
                Yaml yaml = new Yaml(new SafeConstructor(loaderOptions), new Representer(options), options, loaderOptions);
                yaml.dump(data, writer);
                }
            }
        }
}
