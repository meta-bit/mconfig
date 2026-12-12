package org.metabit.platform.support.config.impl.source.filesystem;


interface SearchPathInitializer
    {
    void initSearchPaths(SearchLocationList searchList, String companyName, String applicationName, String subDir, FileConfigStorage storage);
    }
