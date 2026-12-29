---
description: "Context facts in mConfig: what it knows or is told about its environment (host, user, role, cluster, zone, tenant), and how facts find per-host configuration in shared storage such as ZooKeeper."
---
# 2.7 Context Facts

*Since 0.9.2.*

A **fact** is something mConfig knows about the environment it runs in: the host name, the user, the operating
system, and, where someone tells it, the role the program fills, its cluster, zone, region, environment or tenant.

Facts have one job: they **key the shared tiers**. A file in `/etc/opt/acme/shop/` means "this host" by where it
lies. A ZooKeeper ensemble, a Vault server or an NFS share holds the configuration of many hosts in one place; there,
mConfig needs the host's name to find the node meant for it (`/mconfig/hosts/web01`). Facts are those names.

**Rule of thumb:** a [feature](config-features.md) says how mConfig should behave (you set it); a fact says where
mConfig is (it finds out, or you assert it).

## Seeing the facts

In code, `ConfigFactory.getFacts()`:

```java
try (ConfigFactory factory = ConfigFactoryBuilder.create("acme", "shop")
        .setFact(ConfigFactKey.ROLE, "billing")
        .build())
    {
    factory.getFacts().get(ConfigFactKey.HOST)
           .ifPresent(host -> System.out.println(host.getDisplayValue()+" "+host.getKeyForms()));
    }
```

On the command line, `mconfig facts`:

```text
$ mconfig acme:shop facts
Facts for acme / shop:
  host         = web01.example.com  (DETECTED by core, UNKNOWN, key forms [web01.example.com, web01])
  user         = shop  (DETECTED by core, STABLE, key forms [shop])
  os           = LINUX  (DETECTED by core, STABLE)
  environment  = prod  (EXPLICIT by component-file, STABLE, key forms [prod])
```

`search-paths` and `show` start with a short context line (host, user, OS, test mode).

## The vocabulary

| Fact          | Keys scope     | Usually comes from                                        |
|---------------|----------------|-----------------------------------------------------------|
| `host`        | `HOST`         | detected; `setFact`, `MCONFIG_HOSTNAME`                    |
| `instance`    | `HOST`         | cloud modules (instance ID, pod UID)                       |
| `node`        | `HOST`         | Kubernetes (the node a pod runs on)                        |
| `role`        | `CLUSTER`      | `setFact`, component file, `MCONFIG_ROLE`                  |
| `cluster`     | `CLUSTER`      | `setFact`, component file, `MCONFIG_CLUSTER`               |
| `zone`        | `CLOUD`        | `setFact`, component file, cloud modules                   |
| `region`      | `CLOUD`        | `setFact`, component file, cloud modules                   |
| `environment` | `CLOUD`        | `setFact`, component file, `MCONFIG_ENVIRONMENT`           |
| `tenant`      | `ORGANIZATION` | `setFact`, component file, cloud modules                   |
| `user`        | `USER`         | detected (`user.name`)                                     |
| `os`          | none           | detected; selects search paths, never keys a location      |

The filesystem module searches the directories of the operating system the `os` fact names (since 0.9.2; before, it
read the deprecated setting `CURRENT_PLATFORM_OS`). Asserting `os` therefore changes which directories are searched,
for example to look at a Windows layout from Linux in a test.

The scope column is a recommendation all storages follow, so they key a tier the same way. Modules may define facts
of their own, with a prefix (`aws.asg-name`); `mconfig facts` lists them like the others.

## Where facts come from, and who wins

| Level      | Channel                                                                                             |
|------------|-----------------------------------------------------------------------------------------------------|
| `EXPLICIT` | code: `ConfigFactoryBuilder.setFact(key, value)`; also the deprecated `setFeature(HOSTNAME, …)`, `CURRENT_USER_ID`, `CURRENT_PLATFORM_OS` |
|            | the component file `.config/<company>/<app>/mconfig.properties`: `facts/<key>=<value>`               |
|            | environment variables `MCONFIG_HOSTNAME`, `MCONFIG_ROLE`, `MCONFIG_CLUSTER`, `MCONFIG_ENVIRONMENT` (`mconfigsourceenvvar`), only if the application allows runtime settings (`ALLOW_MCONFIG_RUNTIME_SETTINGS`) |
| `CLOUD`    | storage modules, from what their environment tells them                                             |
| `DETECTED` | mConfig itself: host name, user, operating system                                                   |

A higher level wins: what code asserts beats what a module publishes, which beats what mConfig detects. Within
`EXPLICIT`, code wins over the component file, as it does for features.

**The component file cannot set `host`, `instance` or `node`.** It ships inside the JAR, so a value there would give
every installation the same host. Set those in code, through `MCONFIG_HOSTNAME`, or let mConfig detect them; mConfig
ignores such an entry with a WARNING.

**Disagreement is reported, not resolved by luck.** If two publishers at the same level give different values (two
modules, or code and `MCONFIG_ROLE`), the fact is *conflicted*: mConfig logs a WARNING with all values, `mconfig
facts` shows `CONFLICTED`, and no location is keyed by it. Asserting the value in code resolves it. There is no
"first module on the class path wins".

## Key forms

Storages key their locations by the fact's **key forms**, not by the value as found. A key form is the value trimmed,
in lower case, checked against the host-name rules of RFC 1123: labels of `a-z 0-9 -`, 1 to 63 characters, a letter
or digit at both ends, separated by dots, at most 253 characters. Every store in question accepts that (ZooKeeper
node names, Vault paths, directory names).

| Value                 | Key forms                            |
|-----------------------|--------------------------------------|
| `web01.example.com`   | `web01.example.com`, `web01` (host)  |
| `WEB01` (Windows)     | `web01`                              |
| `Billing` (role)      | `billing`                            |
| `ACME Corp`, `..`     | none: the value is shown, but keys nothing |

A host name with several labels has two forms, the full name first (more specific). mConfig takes the host name as
the system has it and makes **no DNS look-up**: on most Linux systems that is the short name only. Where nodes are
named by the full name, assert it (`setFact(ConfigFactKey.HOST, "web01.example.com")` or `MCONFIG_HOSTNAME`).

## Stability and writing

Each fact has a stability:

| Stability   | Meaning                                                                    |
|-------------|----------------------------------------------------------------------------|
| `STABLE`    | survives restart and redeployment: asserted, or known to the publisher      |
| `EPHEMERAL` | ends with the instance (the pod name of a Deployment, an autoscaled VM)     |
| `UNKNOWN`   | nobody can tell; a detected host name is `UNKNOWN`                          |

It decides writing into **shared** storage. A location keyed by a fact in shared storage (ZooKeeper, a shared
directory) is written to only if the fact is `STABLE`. Otherwise a write in that scope goes to the next writable
location, and if there is none, the refusal names the location and the reason. Reading is never restricted.

Why: a pod that writes to `/hosts/<its-pod-name>` leaves a node behind each time it is replaced, and the next pod
never finds what the previous one stored. In local storage (a file on the host) this does not happen, so local
locations are written as before, whatever the stability.

Assert a fact (`setFact`, `MCONFIG_HOSTNAME`) when you know the identity is stable. For the ordinal pod names of a
Kubernetes StatefulSet, the Kubernetes module can tell by itself (`readOwnPod`, see below).

## Locations keyed by facts

A storage can register a location with a fact in it, for example ZooKeeper's `<rootPath>/hosts/{host}`. mConfig
replaces it with one location per key form:

```text
$ mconfig acme:shop search-paths
Context: host web01.example.com (STABLE), user shop, OS LINUX, test mode off
...
 - config:[HOST]:zookeeper:/mconfig/hosts/web01  (keyed: config:[HOST]:zookeeper:/mconfig/hosts/{host})  (shared)
 - config:[HOST]:zookeeper:/mconfig/hosts/web01.example.com  (keyed: config:[HOST]:zookeeper:/mconfig/hosts/{host})  (shared)
```

The full name ranks above the short one (a later location ranks higher within its scope). A fact without a value,
without usable key forms, or in conflict keys nothing: the location is left out, and the rest of the search list works
as before.

Storages with keyed locations in 0.9.2: ZooKeeper (`hosts/{host}` at HOST, `roles/{role}` at CLUSTER, `zones/{zone}`
at CLOUD; see its README). Host overlays for shared directories are planned (MLIB-159).

Modules publishing facts in 0.9.2:

| Module                  | Publishes                                                                             |
|-------------------------|---------------------------------------------------------------------------------------|
| Kubernetes (both)       | `tenant` = the namespace, always; with `readOwnPod=true` in its bootstrap configuration also `role` (label `app.kubernetes.io/name`, else `app`), `node`, and `host` = the pod name, `STABLE` for StatefulSet pods, else `EPHEMERAL` (needs RBAC `get` on pods) |
| AWS Secrets Manager     | with `publishFacts=true`: `instance` (`EPHEMERAL`), `zone`, `region` from the EC2 instance metadata service |
| Environment variables   | `MCONFIG_HOSTNAME`, `MCONFIG_ROLE`, `MCONFIG_CLUSTER`, `MCONFIG_ENVIRONMENT`, if runtime settings are allowed |

## When facts are fixed

Facts become final once the storages have started, while the factory is built. From then on they do not change for
the factory's life: a host renamed while the program runs is not picked up; a new factory sees the new name. Reads
during start-up (a module reading its bootstrap configuration) see no keyed locations yet, so they never bind to a
value that could still change.

## How mConfig detects

What mConfig finds out by itself comes from the classes in `org.metabit.platform.support.config.facts` (since 0.9.2):

| Class               | Finds out                                                                                     | Fact   |
|---------------------|-----------------------------------------------------------------------------------------------|--------|
| `PlatformDetection` | the operating system (`os.name`, the VM for Android), as `OperatingSystem`; the address width | `os`   |
| `HostDetection`     | the host name: kernel host name, `/etc/hostname`, `COMPUTERNAME`, then name resolution         | `host` |
| `UserDetection`     | the user ID (`user.name`)                                                                     | `user` |
| `LaunchDetection`   | how the program was started: the JAR, the main class, the program's own class loader          | (none) |

They work on their own, without building mConfig; each reads through a replaceable `Environment`, so every case can
be tested without the real machine:

```java
OperatingSystem os = PlatformDetection.operatingSystem();   // e.g. LINUX; INVALID if unknown
String host = HostDetection.hostName();                     // null if it cannot be determined
```

Within mConfig, read the facts instead (`getFacts()`): code, the component file or a module may have given a better
value than detection. `OperatingSystem` lists more systems than mConfig detects today, embedded ones included; its
numbers follow the U-Boot boot loader's IDs. The package `org.metabit.platform.support.osdetection` is deprecated and
forwards here until 0.9.10.

## For module authors

- **Read:** the context's `getFacts()` (`ConfigFactoryContext` at `init()`, `BootstrapConfigContext` at
  `postInit()`; since 0.9.2), not the deprecated settings `HOSTNAME`, `CURRENT_USER_ID`, `CURRENT_PLATFORM_OS`. During
  start-up a fact may still change as modules publish; it is final once the factory is built.
- **Publish:** declare the fact in the module descriptor (`ConfigModuleDescriptor.builder(id).fact(ConfigFactKey.ZONE)`),
  then publish in the storage's `init()` or `postInit()` through `ctx.getFactsPublisher(moduleID).publish(key, value,
  ConfigFact.Level.CLOUD, stability)`. Level `CLOUD` for what the environment says, `EXPLICIT` only for operator
  assertions the application allowed. Publishing an undeclared key, or after the facts are final, throws.
- **Key locations:** `ConfigStorageLocations.keyed(scope, storage, format, ConfigFactKey.HOST, "/root/hosts/{host}",
  form -> root + "/hosts/" + form)`. Build the handle below your own root; key forms never contain `/` or `..`.
- **Shared:** locations of storages in the categories `SHARED` and `SECRET_STORE_SHARED` are marked shared
  automatically; for others, `ConfigStorageLocations.shared(location)`. A shared location stays shared.
