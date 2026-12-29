package org.metabit.platform.support.config.impl.source.filesystem;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;

/**
 * whether a directory an environment variable points to may be trusted for its scope (MLIB-204, systemd
 * {@code $CONFIGURATION_DIRECTORY}): the variable is only a pointer, so the target must look like what the scope
 * means. HOST: the directory and every parent owned by root, none writable by group or others (as sshd's
 * {@code StrictModes}). USER: the directory owned by the current user, parents by root or that user, none writable by
 * group or others.
 * <p>
 * A best effort from Java's file attributes: POSIX ACLs, bind mounts in namespaces, security labels and immutable
 * flags are not seen, and the directory may change between check and read. Only the directory and its parents are
 * checked, not the files in it.
 */
final class DirectoryTrust
{
    /** the attributes of one path, as far as Java reports them. */
    static final class Attributes
    {
        final Integer                  uid;   // null if the platform has no "unix:uid" attribute
        final String                   owner;
        final Set<PosixFilePermission> permissions;

        Attributes(Integer uid, String owner, Set<PosixFilePermission> permissions)
            {
            this.uid = uid;
            this.owner = owner;
            this.permissions = permissions;
            }
    }

    /** reads the attributes of one path, without following a link. */
    interface AttributeReader
    {
        Attributes read(Path path) throws IOException;
    }

    /** the platform's attributes: POSIX attributes, and the numeric owner where OpenJDK offers it (Linux, macOS). */
    static final AttributeReader POSIX = path->
        {
        PosixFileAttributes a = Files.readAttributes(path, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        Integer uid = null;
        try
            {
            Object value = Files.getAttribute(path, "unix:uid", LinkOption.NOFOLLOW_LINKS);
            if (value instanceof Integer)
                { uid = (Integer) value; }
            }
        catch (UnsupportedOperationException|IllegalArgumentException e)
            {
            // no "unix" view: the owner name decides
            }
        return new Attributes(uid, a.owner().getName(), a.permissions());
        };

    private final AttributeReader reader;

    DirectoryTrust(AttributeReader reader)
        {
        this.reader = reader;
        }

    /**
     * @param realDir  the directory, already resolved ({@code toRealPath()})
     * @param userName for USER: the current user's name; null for HOST (root)
     * @return null if trusted, else the reason (for a WARNING)
     */
    String check(Path realDir, String userName)
        {
        for (Path p = realDir; p != null; p = p.getParent())
            {
            Attributes a;
            try
                { a = reader.read(p); }
            catch (IOException|UnsupportedOperationException|SecurityException e)
                { return "the attributes of "+p+" cannot be read"; }
            boolean ownedByRoot = (a.uid != null) ? (a.uid == 0) : "root".equals(a.owner);
            boolean ownedByUser = (userName != null) && userName.equals(a.owner);
            boolean ownerOk;
            if (userName == null)
                { ownerOk = ownedByRoot; }
            else
                { ownerOk = (p.equals(realDir)) ? ownedByUser : (ownedByUser || ownedByRoot); }
            if (!ownerOk)
                { return p+" is owned by "+a.owner+((userName == null) ? ", not by root" : ", not by "+userName+((p.equals(realDir)) ? "" : " or root")); }
            if (a.permissions.contains(PosixFilePermission.GROUP_WRITE) || a.permissions.contains(PosixFilePermission.OTHERS_WRITE))
                { return p+" is writable by group or others"; }
            }
        return null;
        }
}
//___EOF___
