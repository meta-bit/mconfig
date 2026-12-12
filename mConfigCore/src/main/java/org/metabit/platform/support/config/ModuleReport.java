package org.metabit.platform.support.config;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor.ContributionKind;
import org.metabit.platform.support.config.interfaces.StorageCategory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * what a factory decided about modules and their contributions, and the storage order it uses: for debugging and
 * development ({@code mconfig modules}), and for tests that check a module was used.
 * <p>
 * Obtained through {@link ConfigFactoryDiagnostics#of(ConfigFactory)}. A report is a snapshot.
 * <p>
 * The reason texts are for humans; don't parse them. They are handed out as they are: text from outside the library
 * (exception messages, file names) may be in them, so escape them before putting them into logs or other output.
 * <p>
 * API stability: <b>evolving</b>.
 *
 * @since 0.9.0
 */
public final class ModuleReport
{
    /** how complete a report is. */
    public enum Status
    {
        /** the factory has finished {@code build()}; the report covers every decision. */
        COMPLETE,
        /** asked for while {@code build()} is still running (from a factory hook or {@code postInit()}); decisions so far. */
        INCOMPLETE,
        /** the factory implementation does not report its decisions; the lists are empty, which does not mean "nothing refused". */
        NOT_AVAILABLE
    }

    /** one decision about a module, or about one of its contributions. */
    public static final class Decision
    {
        private final String           moduleID;
        private final ContributionKind kind;
        private final String           contributionID;
        private final boolean          accepted;
        private final String           reason;

        /**
         * @param moduleID       the module's ID
         * @param kind           the contribution's kind; null for a decision about the module itself
         * @param contributionID the contribution's ID; null for a decision about the module itself
         * @param accepted       whether it is used
         * @param reason         why, for humans; may be null for an accepted one
         */
        public Decision(String moduleID, ContributionKind kind, String contributionID, boolean accepted, String reason)
            {
            this.moduleID = Objects.requireNonNull(moduleID, "moduleID");
            this.kind = kind;
            this.contributionID = contributionID;
            this.accepted = accepted;
            this.reason = reason;
            }

        /** @return the module's ID */
        public String getModuleID() { return moduleID; }

        /** @return the contribution's kind; null if the decision is about the module itself */
        public ContributionKind getKind() { return kind; }

        /** @return the contribution's ID; null if the decision is about the module itself */
        public String getContributionID() { return contributionID; }

        /** @return true if used */
        public boolean isAccepted() { return accepted; }

        /** @return why, for humans; may be null */
        public String getReason() { return reason; }

        @Override
        public String toString()
            {
            StringBuilder sb = new StringBuilder(moduleID);
            if (kind != null)
                { sb.append(' ').append(kind.name().toLowerCase(java.util.Locale.ROOT)).append(' ').append(contributionID); }
            sb.append(accepted ? ": accepted" : ": refused");
            if (reason != null)
                { sb.append(" (").append(reason).append(')'); }
            return sb.toString();
            }
    }

    /** one storage's place in the order within a scope. */
    public static final class StorageRank
    {
        private final String          storageID;
        private final StorageCategory category;
        private final boolean         explicitlyListed;

        /**
         * @param storageID        the storage ID
         * @param category         its category; null if it has none
         * @param explicitlyListed true if an explicit {@code STORAGE_TYPE_PRIORITIES} names it
         */
        public StorageRank(String storageID, StorageCategory category, boolean explicitlyListed)
            {
            this.storageID = Objects.requireNonNull(storageID, "storageID");
            this.category = category;
            this.explicitlyListed = explicitlyListed;
            }

        /** @return the storage ID */
        public String getStorageID() { return storageID; }

        /** @return the category; null if none */
        public StorageCategory getCategory() { return category; }

        /** @return true if ranked by an explicit {@code STORAGE_TYPE_PRIORITIES} */
        public boolean isExplicitlyListed() { return explicitlyListed; }

        @Override
        public String toString() { return storageID+" ("+((category == null) ? "no category" : category.name())+(explicitlyListed ? ", listed" : "")+")"; }
    }

    /**
     * one storage instance the factory created or tried to: a provider's default instance, or one for a source the
     * application added. Shared instances appear once.
     */
    public static final class StorageInstanceRecord
    {
        private final String  storageID;
        private final String  instanceID;
        private final boolean defaultInstance;
        private final boolean used;
        private final String  reason;

        /**
         * @param storageID       the storage (provider) ID
         * @param instanceID      the instance ID; null if no instance came into being
         * @param defaultInstance true for a provider's default instance, false for one made for an added source
         * @param used            whether its locations are in use
         * @param reason          why not, for humans; may be null for a used one
         */
        public StorageInstanceRecord(String storageID, String instanceID, boolean defaultInstance, boolean used, String reason)
            {
            this.storageID = Objects.requireNonNull(storageID, "storageID");
            this.instanceID = instanceID;
            this.defaultInstance = defaultInstance;
            this.used = used;
            this.reason = reason;
            }

        /** @return the storage (provider) ID */
        public String getStorageID() { return storageID; }

        /** @return the instance ID; null if no instance came into being */
        public String getInstanceID() { return instanceID; }

        /** @return true for a provider's default instance, false for one made for a source the application added */
        public boolean isDefaultInstance() { return defaultInstance; }

        /** @return true if its locations are in use */
        public boolean isUsed() { return used; }

        /** @return why, for humans; may be null */
        public String getReason() { return reason; }

        @Override
        public String toString()
            {
            StringBuilder sb = new StringBuilder(storageID);
            sb.append(' ').append((instanceID == null) ? "(no instance)" : instanceID);
            sb.append(defaultInstance ? " default" : " added");
            sb.append(used ? ": used" : ": not used");
            if (reason != null)
                { sb.append(" (").append(reason).append(')'); }
            return sb.toString();
            }
    }

    private static final ModuleReport NOT_AVAILABLE_REPORT = new ModuleReport(Status.NOT_AVAILABLE, Collections.emptyList(), Collections.emptyList(), Collections.emptyList());

    private final Status                      status;
    private final List<Decision>              decisions;
    private final List<StorageRank>           storageOrder;
    private final List<StorageInstanceRecord> storageInstances;

    /**
     * @param status           how complete the report is
     * @param decisions        the decisions, in the order they were made
     * @param storageOrder     the storages in use, highest rank first
     * @param storageInstances the storage instances, in the order they were started
     */
    public ModuleReport(Status status, List<Decision> decisions, List<StorageRank> storageOrder, List<StorageInstanceRecord> storageInstances)
        {
        this.status = Objects.requireNonNull(status, "status");
        this.decisions = Collections.unmodifiableList(new ArrayList<>(decisions));
        this.storageOrder = Collections.unmodifiableList(new ArrayList<>(storageOrder));
        this.storageInstances = Collections.unmodifiableList(new ArrayList<>(storageInstances));
        }

    /** @return the report of a factory that does not report its decisions */
    public static ModuleReport notAvailable() { return NOT_AVAILABLE_REPORT; }

    /** @return how complete this report is */
    public Status getStatus() { return status; }

    /** @return the decisions, in the order they were made; unmodifiable */
    public List<Decision> getDecisions() { return decisions; }

    /** @return the storages in use, highest rank within a scope first; unmodifiable */
    public List<StorageRank> getStorageOrder() { return storageOrder; }

    /** @return the storage instances, in the order they were started; unmodifiable */
    public List<StorageInstanceRecord> getStorageInstances() { return storageInstances; }
}
//___EOF___
