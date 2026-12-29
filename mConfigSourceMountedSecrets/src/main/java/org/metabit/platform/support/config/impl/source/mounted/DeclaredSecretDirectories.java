package org.metabit.platform.support.config.impl.source.mounted;

import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.source.mounted.MountPoint;
import org.metabit.platform.support.config.source.mounted.MountPoints;
import org.metabit.platform.support.config.source.mounted.MountedSecretsFeatures;
import org.metabit.platform.support.config.spi.LogSafe;
import org.metabit.platform.support.config.spi.PolicyLocationGuard;

import java.nio.file.FileSystems;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * the secret directories the application declares in {@link MountedSecretsFeatures#DIRECTORIES} (MLIB-204): Docker/
 * Compose and Podman secrets, systemd credentials. Entry syntax {@code [SCOPE:]DIR} or
 * {@code [SCOPE:]CONFIG=DIR[/PREFIX*]}; see the setting for the rules.
 */
public final class DeclaredSecretDirectories implements MountPoints
{
    private static final Pattern SCOPE_PREFIX = Pattern.compile("(\\w+):(.+)", Pattern.DOTALL);
    // as the factory accepts configuration names (letters, digits, . _ - and inner spaces); no / \ : =
    private static final Pattern CONFIG_NAME  = Pattern.compile("[a-zA-Z0-9._\\-]+(?: [a-zA-Z0-9._\\-]+)*");

    /** {@inheritDoc} The directories of the entries; refusals are reported by {@link #mountPointsFromSettings}. */
    @Override
    public List<Path> fromSettings(FactorySettings settings)
        {
        List<Path> result = new ArrayList<>();
        for (MountPoint mp : mountPointsFromSettings(settings, null))
            { result.add(mp.getDirectory()); }
        return result;
        }

    /**
     * @throws org.metabit.platform.support.config.ConfigException (ARGUMENT_REFUSED) for a {@code POLICY:} entry
     *                                                             outside test mode without the code-only opt-in
     */
    @Override
    public List<MountPoint> mountPointsFromSettings(FactorySettings settings, ConfigLoggingInterface logger)
        {
        List<String> entries = settings.getStrings(MountedSecretsFeatures.DIRECTORIES);
        if (entries.isEmpty())
            { return Collections.emptyList(); }
        List<MountPoint> result = new ArrayList<>();
        for (String entry : entries)
            {
            MountPoint mp = parse(entry, settings, logger);
            if (mp != null)
                { result.add(mp); }
            }
        return Collections.unmodifiableList(result);
        }

    /**
     * @param raw      one entry of the setting
     * @param settings for the POLICY check
     * @param logger   for warnings; may be null
     * @return the mount point, or null if the entry is empty or refused (warned)
     */
    static MountPoint parse(String raw, FactorySettings settings, ConfigLoggingInterface logger)
        {
        if (raw == null)
            { return null; }
        String entry = raw.trim();
        if (entry.isEmpty())
            { return null; }

        ConfigScope scope = ConfigScope.SESSION;
        String rest = entry;
        Matcher m = SCOPE_PREFIX.matcher(entry);
        if (m.matches() && !isDriveLetter(m.group(1)))
            {
            try
                { scope = ConfigScope.valueOf(m.group(1).toUpperCase(Locale.ROOT)); }
            catch (IllegalArgumentException e)
                {
                // a misspelt scope must not silently turn into a path in the default scope
                return refuse(logger, entry, "unknown scope \""+LogSafe.text(m.group(1))+"\". Valid: "+Arrays.toString(ConfigScope.values()));
                }
            rest = m.group(2);
            }
        PolicyLocationGuard.checkApplicationLocation(settings, scope, MountedSecretsFeatures.DIRECTORIES.name()+" entry \""+LogSafe.text(entry)+"\"");

        // CONFIG=DIR: split at the first '=' only if the part before it is a configuration name; /data/a=b is a directory
        String config = null;
        String pathPart = rest;
        int eq = rest.indexOf('=');
        if (eq > 0)
            {
            String candidate = rest.substring(0, eq).trim();
            if (isConfigName(candidate))
                {
                config = candidate;
                pathPart = rest.substring(eq+1);
                }
            }
        pathPart = pathPart.trim();

        // a single trailing '*' in the last segment: file-name prefix (flat layout only)
        String prefix = null;
        int star = pathPart.indexOf('*');
        if (star >= 0)
            {
            if (star != pathPart.length()-1)
                { return refuse(logger, entry, "only a single trailing '*' is allowed, as a file-name prefix"); }
            if (config == null)
                { return refuse(logger, entry, "a file-name prefix needs a configuration: CONFIG=DIR/PREFIX*"); }
            int sep = lastSeparator(pathPart);
            if (sep < 0)
                { return refuse(logger, entry, "only absolute paths are accepted"); }
            prefix = pathPart.substring(sep+1, star);
            pathPart = directoryPart(pathPart, sep);
            }

        Path dir;
        try
            { dir = Paths.get(pathPart); }
        catch (InvalidPathException e)
            { return refuse(logger, entry, "not a valid path"); }
        if (!dir.isAbsolute())
            { return refuse(logger, entry, "only absolute paths are accepted (the working directory must not choose a secret source)"); }
        for (Path element : dir)
            {
            if ("..".equals(element.toString()))
                { return refuse(logger, entry, "'..' segments are not accepted"); }
            }
        return MountPoint.declared(dir, scope, config, prefix);
        }

    static boolean isConfigName(String s)
        {
        return !s.equals(".") && !s.equals("..") && CONFIG_NAME.matcher(s).matches();
        }

    private static boolean isDriveLetter(String s)
        {
        return (s.length() == 1) && Character.isLetter(s.charAt(0));
        }

    /**
     * the directory before the last separator; a root keeps its separator ({@code /*} → {@code /}, {@code C:\*} →
     * {@code C:\}, as {@code C:} alone would be drive-relative).
     */
    static String directoryPart(String path, int sep)
        {
        if (sep == 0)
            { return path.substring(0, 1); }
        if ((sep == 2) && (path.charAt(1) == ':') && Character.isLetter(path.charAt(0)))
            { return path.substring(0, 3); }
        return path.substring(0, sep);
        }

    private static int lastSeparator(String path)
        {
        int sep = path.lastIndexOf('/');
        if ("\\".equals(FileSystems.getDefault().getSeparator()))
            { sep = Math.max(sep, path.lastIndexOf('\\')); }
        return sep;
        }

    private static MountPoint refuse(ConfigLoggingInterface logger, String entry, String reason)
        {
        if (logger != null)
            { logger.warn(MountedSecretsFeatures.DIRECTORIES.name()+" entry \""+LogSafe.text(entry)+"\" skipped: "+reason); }
        return null;
        }
}
//___EOF___
