package org.metabit.platform.support.config.interfaces;

import org.metabit.platform.support.config.ConfigLocation;

import java.net.URL;
import java.nio.file.Path;
import java.util.List;

/**
 * where a storage instance puts what it finds for a binary configuration ({@code Configuration.getBlob...}):
 * files, resources or bytes it holds in memory.
 * <p>
 * API stability: <b>evolving</b>.
 *
 * @since 0.9.0, replacing the internal {@code impl.BlobConfiguration} in the storage SPI (MLIB-93 phase B)
 */
public interface BlobSink
{
    /** @return the file name extensions to look for, as configured; may be empty (then the name alone) */
    List<String> getFilenameExtensions();

    /**
     * a file found for the configuration.
     *
     * @param location  the file's location
     * @param file      the file
     * @param writeable whether it may be written through this configuration
     */
    void addFile(ConfigLocation location, Path file, boolean writeable);

    /**
     * a directory where a file for the configuration may be created later.
     *
     * @param location     the directory's location
     * @param locationPath the directory
     */
    void addPath(ConfigLocation location, Path locationPath);

    /**
     * a read-only resource, e.g. in a JAR.
     *
     * @param url      the resource
     * @param location its location
     */
    void addURLstream(URL url, ConfigLocation location);

    /**
     * content the instance holds in memory (e.g. a Kubernetes ConfigMap entry), read-only.
     *
     * @param location where the content comes from
     * @param bytes    the content; the sink keeps a copy
     */
    void addBytes(ConfigLocation location, byte[] bytes);
}
//___EOF___
