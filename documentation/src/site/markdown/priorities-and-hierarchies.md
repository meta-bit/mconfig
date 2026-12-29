---
description: "How mConfig orders search lists, ranks storages within one scope by storage category, and distinguishes potential locations from active layers."
---
# 2.3 Priorities and Hierarchies


## Search List and Priority
The `ConfigFactory` maintains an ordered **Search List** of locations. This order is crucial for two reasons:

1.  **Finding and Creating Configurations:** When looking for a configuration
    or creating a new one (e.g., via `ConfigUtil.whereToPutMyFiles`),
    mConfig searches through the list and picks the **first** matching writeable location.
    Thus, entries earlier in the search list have higher priority for discovery and creation.
2.  **Layered Overrides (Reading):** Configurations are composed of multiple layers.
    Layers from more specific [Scopes](scopes.md) (e.g., `RUNTIME`) always override more
    generic scopes (e.g., `HOST`).
    Within the **same scope**, however, the search list determines priority:
    layers from locations appearing **later** in the search list are added later
    to the configuration stack and thus **override** layers from locations
    appearing earlier in the same scope.
    Since 0.9.0 the order of storages within a scope comes from their **storage category** (in memory,
    secret stores, deployment, local, shared, bundled), unless `STORAGE_TYPE_PRIORITIES` is set; see
    [How it works](how-it-works.md#default-scope-and-source-hierarchy).
    Example, `SESSION` in a Kubernetes pod (since 0.9.0): a mounted Secret volume (secret store) overrides an
    environment variable (deployment), which overrides a mounted ConfigMap volume (deployment, by storage ID).
    All three come from the pod spec, so local files in `USER` or `HOST` do not override them; `RUNTIME` does.
    The same holds for a secret directory the application declares in `MOUNTED_SECRETS_DIRECTORIES` (since 0.9.2;
    Docker/Compose, Podman, systemd): a file in `/run/secrets` overrides an environment variable of the same key and
    any `HOST` file; declared directories rank above Kubernetes Secret volumes.
    On Linux, a directory systemd announces with `ConfigurationDirectory=` (since 0.9.2) ranks highest within `HOST`
    (or `USER`, for user units), above `/etc/opt/<company>/<app>` and the XDG directories; see
    [Security Model](security-model.md#systemd-configurationdirectory) for when it is used.

### How values combine: sections merge, lists replace

Each key is looked up on its own, through the layers from highest to lowest priority; the first layer that has the
key provides the value.

- **Sections merge key by key.** A `USER` file that sets only `server/port` overrides that one key; `server/host`
  still comes from `HOST` or the bundled defaults.
- **A list is one value and is replaced as a whole.** A list from a higher-priority layer replaces the list of
  lower layers completely; mConfig does not append, combine or remove items, and there are no merge directives in
  the files. To extend a bundled list, repeat its items in the overriding file. An empty list (`servers: []` in
  YAML, `servers=` in a `.properties` file) clears it.

```yaml
# HOST: /etc/opt/<company>/<app>/svc.yaml
servers: [a.example.org, b.example.org]
server: { host: localhost, port: 8080 }
```

```yaml
# USER: ~/.config/<company>/<app>/svc.yaml
servers: [c.example.org]
server: { port: 9090 }
```

Result: `getListOfStrings("servers")` is `[c.example.org]`, `server/port` is `9090`, `server/host` is `localhost`.

Formats with lists (YAML, JSON, TOML) deliver a list of scalars as one entry. Lists that contain sections or other
lists cannot be read as values yet. In flat formats (`.properties`, INI, environment variables) a list is written
as one string: `getListOfStrings()` splits it at commas, trims the items and drops empty ones; an item cannot
contain a comma there.

The rule is the same in every format and every storage. A per-entry choice (append, or union) in the
[schema](configuration-schemas.md) is a possible later addition, not available today.

### Locations keyed by facts (since 0.9.2)

Locations in shared storage are keyed by [facts](context-facts.md): ZooKeeper reads `<rootPath>/hosts/<host>` at
HOST, `<rootPath>/roles/<role>` at CLUSTER, `<rootPath>/zones/<zone>` at CLOUD. Facts add no ordering rule of their
own; the location takes its place in its scope like any other. Within it, the full host name ranks above the short
name, and a storage registers a role's node after its cluster-wide node, so the more specific wins. A fact without a
usable value keys nothing, and the search list works as without it.

## Potential (Candidate) Locations vs. Instantiated Layers

An important architectural aspect of mConfig is the separation between candidate search locations and active configuration layers:

- **Candidate Locations (`ConfigLocation` via `ConfigFactory.getSearchList()`):**
  The factory's search list contains all potential `ConfigLocation`s evaluated 
   by active storage providers (e.g., standard filesystem paths across scopes). 
   Candidate directories are retained in the search list even if they do not 
   exist on disk at initialization time. When a missing directory or file
   is created at runtime, storages that watch their locations (such as the
   filesystem storage) detect it and bind the new source.
- **Active Locations (`ConfigLocation` via `Configuration.getSourceLocations()`):**
  Represents only the locations that currently exist and contributed
  active data layers to a specific `Configuration` handle.

- **Active Layers (`ConfigLayerInterface`):**
  The concrete in-memory representations of parsed configuration entries
  contributing to the configuration stack. These are internal; library code
  reaches them via `LayeredConfiguration.getLayers()`, which is not part of
  the public `Configuration` API.

- **Discovered Configurations (`ConfigDiscoveryInfo` via `ConfigFactory.listAvailableConfigurations()`):**
  Scans all candidate locations in `getSearchList()` and returns metadata for configuration files that currently exist.

