package org.metabit.platform.support.config.mockups;
   /*
    make a set of solid mockups for testing purposes.
    (whether here in the core test sources, or potentially in a separate module?)
    for the latter consider a test-jar dependency like this:

    <dependency>
        <groupId>org.metabit.platform.support.config.test</groupId>
        <artifactId>module-with-test-sources</artifactId>
        <version>${project.version}</version>
        <type>test-jar</type>
        <scope>test</scope>
    </dependency>
*/
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.impl.ConfigFactoryInstanceContext;
import org.metabit.platform.support.config.impl.ConfigFactorySettings;
import org.metabit.platform.support.config.impl.DefaultConfigFactory;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.source.core.InMemoryLayerStorage;

/**
 * a mockup of a mConfig ConfigFactory for testing purposes.
 * It creates a single layer of in-memory runtime storage.
 * <p>
 * Adding file test storages for testing purposes is possible, but not implemented here.
 */
public class MockConfigFactory extends DefaultConfigFactory
{
    public MockConfigFactory()
        {
        super();
        // instantiate default settings
        ConfigFactorySettings cfSettings = new ConfigFactorySettings();
        ConfigFactorySettings.initDefaults(cfSettings);
        this.ctx = new ConfigFactoryInstanceContext(cfSettings);
        init(ctx);
        // normally performed in findConfigFactory during DefaultConfigFactory construction.
        this.evaluateRequirements(ctx.getSettings());
        }

    public MockConfigFactory(ConfigFactoryInstanceContext ctx)
        {
        super();
        // check and use input
        assert (ctx != null);
        this.ctx = ctx;
        // calling super.initialize(ctx); would get all the sources and layers in the search list, which we do not want here.
        init(ctx);
        // normally performed in findConfigFactory during DefaultConfigFactory construction.
        this.evaluateRequirements(ctx.getSettings());
        }

    private static void init(ConfigFactoryInstanceContext ctx)
        {
        assert (ctx.getSearchList().getEntries().isEmpty()); // we assumed the search list is empty to start with.
        installChangeTracking(ctx); // as initialize() does
        // create an in-memory-storage instance
        InMemoryLayerStorage testStorageInRAM = new InMemoryLayerStorage();
        testStorageInRAM.init(ctx); // important to call init() first!
        // what the factory does with a default instance's locations
        for (ConfigStorageLocation location : testStorageInRAM.getDefaultLocations())
            { ctx.getSearchList().insertAtScopeEnd(location, location.getScope()); }
        assert (!ctx.getSearchList().getEntries().isEmpty());
        }

    // @TODO here, add a function to add file test paths, with scopes.

}
//___EOF___
