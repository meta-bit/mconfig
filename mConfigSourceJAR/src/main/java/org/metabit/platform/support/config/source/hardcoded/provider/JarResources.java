package org.metabit.platform.support.config.source.hardcoded.provider;

import java.io.IOException;
import java.net.JarURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.util.jar.JarFile;

/**
 * opens the JAR a {@code jar:} resource URL points into, for listing its entries (module internal, not exported).
 * <p>
 * The JAR is opened through the URL's own {@link JarURLConnection}, not by turning the URL into a file path. So
 * whatever registered the URL's handler also opens the JAR: the JDK for {@code jar:file:} URLs, Spring Boot's loader
 * for the {@code jar:nested:} URLs of an executable Boot JAR ({@code BOOT-INF/classes}, nested JARs; MLIB-211). Cutting
 * the URL at the first {@code !} handled only the first kind.
 */
public final class JarResources
{
    private JarResources() { }

    /**
     * @param jarUrl a {@code jar:} URL of a resource or directory inside a JAR
     * @return the JAR, opened uncached; the caller closes it. Its entry names are relative to that JAR (for a
     * Boot {@code BOOT-INF/classes} directory: relative to that directory).
     * @throws IOException if the URL's handler gives no JAR connection, or the JAR cannot be opened
     */
    public static JarFile open(URL jarUrl)
            throws IOException
        {
        URLConnection connection = jarUrl.openConnection();
        if (!(connection instanceof JarURLConnection))
            { throw new IOException("no JAR connection for a URL of protocol "+jarUrl.getProtocol()); }
        // uncached: a cached JarFile is shared with the class loader, and closing it would break the loader's reads
        connection.setUseCaches(false);
        return ((JarURLConnection) connection).getJarFile();
        }
}
//___EOF___
