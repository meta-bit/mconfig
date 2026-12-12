package org.metabit.platform.support.config.interfaces;

import org.metabit.platform.support.config.ConfigCheckedException;
import org.metabit.platform.support.config.ConfigParseException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.List;

/**
 * A format for blob-like content (files, JAR resources, ZooKeeper nodes, Kubernetes data entries).
 * <p>
 * <b>Contract between formats and storages (since 0.8.17).</b> A format is a helper of the storage that found the
 * content: it knows the syntax, the storage knows the context (which configuration, its schema, whether the location
 * is a secret store).
 * <ul>
 * <li>The storage opens the content; the format only parses it (since 0.9.0). {@link #readStream} returns a layer,
 *     or throws {@link ConfigParseException}. It does not return {@code null}; empty content gives an empty layer.
 *     The storage owns the stream and closes it; the format may close it too.</li>
 * <li>The location handed to {@link #readStream} is the layer's own location, made by the storage with
 *     {@link ConfigStorageLocation#child} and carrying the storage's handle (a file storage: the file's {@code Path}).
 *     The layer reports exactly this location; the format does not derive another one from it.</li>
 * <li>Content that cannot be read as this format (syntax errors, unsupported top-level structure, unreadable
 *     input) is reported by throwing {@link ConfigParseException} with what the parser knows: position, key path,
 *     the parser's exception. The format does not log the problem and records no event itself.</li>
 * <li>The storage catches the exception and hands it to
 *     {@code org.metabit.platform.support.config.spi.ParseProblemReporter}, together with its context. The reporter
 *     decides whether the parser's own text, which may quote content, can be shown, and writes the log line and the
 *     PARSE event. The storage then continues without that layer.</li>
 * </ul>
 *
 * @version $Id: $Id
 */
public interface ConfigFileFormatInterface extends ConfigFormatInterface
{
    /**
     * <p>getFilenameExtensions.</p>
     *
     * @return a {@link java.util.List} object
     */
    List<String> getFilenameExtensions(); // must not be null, return empty List if none.

    /**
     * Parse content into a layer.
     *
     * @param inputStream the content, opened by the storage
     * @param location the layer's own location, made by the storage; the layer reports it as is
     * @return config layer; never null
     * @throws ConfigParseException if the content cannot be read as this format; see the interface description
     */
    ConfigLayerInterface readStream(InputStream inputStream, final ConfigStorageLocation location) throws ConfigParseException;
    /**
     * <p>createFile.</p>
     *
     * @param fileWithFullPath a {@link java.nio.file.Path} object
     * @param location the location the file is created at
     * @return a {@link org.metabit.platform.support.config.interfaces.ConfigLayerInterface} object
     */
    ConfigLayerInterface createFile(Path fileWithFullPath, final ConfigStorageLocation location);

    /**
     * Write the contents of a ConfigLayer back to its source (e.g. file).
     *
     * @param layer the layer to write back.
     * @throws ConfigCheckedException on I/O or format conversion errors.
     */
    void writeFile(ConfigLayerInterface layer) throws ConfigCheckedException;
}
//___EOF___
