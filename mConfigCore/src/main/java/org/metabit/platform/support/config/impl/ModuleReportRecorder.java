package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.ModuleReport;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * collects what a factory decides while {@code build()} runs (modules, contributions, storage instances), and makes
 * {@link ModuleReport} snapshots of it. Written by the builder and the factory during {@code build()}; read from any
 * thread afterwards, hence synchronised.
 * <p>
 * Internal implementation class (MLIB-170, step 8).
 */
final class ModuleReportRecorder
{
    private final List<ModuleReport.Decision>              decisions = new ArrayList<>();
    private final List<ModuleReport.StorageInstanceRecord> instances = new ArrayList<>();
    private       boolean                                  complete;

    /** @param newDecisions decisions about modules and contributions, in the order they were made; replaces earlier ones */
    synchronized void setDecisions(Collection<ModuleReport.Decision> newDecisions)
        {
        decisions.clear();
        decisions.addAll(newDecisions);
        }

    /**
     * @param storageID       the storage (provider) ID
     * @param instanceID      the instance ID; null if no instance came into being
     * @param defaultInstance true for a provider's default instance
     * @param used            whether its locations are in use
     * @param reason          why not; null for a used one
     */
    synchronized void instance(String storageID, String instanceID, boolean defaultInstance, boolean used, String reason)
        {
        instances.add(new ModuleReport.StorageInstanceRecord(storageID, instanceID, defaultInstance, used, reason));
        }

    /** {@code build()} has finished: from now on reports are complete. */
    synchronized void markComplete()
        {
        complete = true;
        }

    /**
     * @param activeStorageIDs the IDs of the storages in use (accepted providers)
     * @param order            the rank within a scope; null if no builder set one
     * @return a snapshot
     */
    synchronized ModuleReport snapshot(Collection<String> activeStorageIDs, StorageOrder order)
        {
        List<ModuleReport.StorageRank> ranks = new ArrayList<>();
        if (order != null)
            {
            for (String id : order.sorted(activeStorageIDs))
                { ranks.add(new ModuleReport.StorageRank(id, order.categoryOf(id), order.isExplicitlyListed(id))); }
            }
        return new ModuleReport(complete ? ModuleReport.Status.COMPLETE : ModuleReport.Status.INCOMPLETE, decisions, ranks, instances);
        }
}
//___EOF___
