---
description: "Find out where mConfig looks and what it found: search lists, active source locations, discovered configurations, and raw or binary files."
---
# 3.3 Getting Information

## 3.3.1 Locations: Potential vs. Instantiated

mConfig makes a clear architectural distinction between *candidate / potential search locations* and *active / instantiated layers*:

### 3.3.1.1 Potential Search List (`getSearchList()`)
Where is the overall `ConfigFactory` looking across all scopes and storage providers?
`ConfigFactory.getSearchList()` returns the ordered list of all candidate `ConfigLocation` instances.

Candidate directories remain in this search list even if they do not exist on disk at initialization time. If a user or process creates one of these directories or files later while the application runs, background change checkers detect it and automatically bind the new configuration.

```java
List<ConfigLocation> searchList = configFactory.getSearchList();
System.out.println("Search list (candidate locations):");
for (ConfigLocation location : searchList) {
    System.out.println("\t" + location.getScope() + "\t" + location.toLocationString());
}
```

`toLocationString()` has the form `config:[SCOPE]:storage:/handle`; it names the storage, so there is no separate
getter for it. `ConfigLocation` is read-only (since 0.9.0): scope, location string, URI and `isWriteable()`.

### 3.3.1.2 Active Source Locations (`getSourceLocations()`)
To see which locations actually exist and contributed active data layers to a specific loaded `Configuration`:

```java
Configuration cfg = configFactory.getConfig("network");
System.out.println("Active source locations:");
for (ConfigLocation location : cfg.getSourceLocations()) {
    System.out.println("\t" + location.getScope() + "\t" + location.getURI("", null));
}
```

For a file, the URI is that of the file the data came from, e.g. `file:///home/me/.config/ACME/demoApp/network.properties`.

### 3.3.1.3 Discovered Configurations (`listAvailableConfigurations()`)
To scan candidate locations and list all configuration files that currently exist with their metadata:

```java
Set<ConfigDiscoveryInfo> discovered = configFactory.listAvailableConfigurations();
for (ConfigDiscoveryInfo info : discovered) {
    System.out.println(info.getConfigName() + " (" + info.getFormat() + ") in " + info.getScope());
}
```

### 3.3.1.4 Directory of a File Location
`ConfigLocation` has no path getter, but a file location has a `file:` URI, and `java.nio.file.Paths` turns it into a
path. What the path points at depends on where the location comes from:

| Location from                                     | `getURI("", null)` is                              | Directory                                  |
|:--------------------------------------------------|:---------------------------------------------------|:-------------------------------------------|
| `factory.getSearchList()`                         | the directory searched (it may not exist yet)      | the path itself                            |
| `cfg.getSourceLocations()`, `entry.getLocation()` | the file read; for mounted secrets, its directory  | the file's parent; for a directory, itself |

Locations of other storages (JAR resources, environment variables, Vault, Kubernetes, …) have other URI schemes and
no directory; check the scheme first.

```java
for (ConfigLocation loc : cfg.getSourceLocations()) {
    URI uri = loc.getURI("", null);
    if (!"file".equals(uri.getScheme())) continue;
    Path path = Paths.get(uri);
    Path directory = Files.isDirectory(path) ? path : path.getParent();
    System.out.println(loc.getScope() + "\t" + directory);
}
```

A version that is compiled with every build is in `examples/snippets.md`, section 10. To pick a directory where
your application can put files of its own, use `ConfigUtil.whereToPutMyFiles(...)`, see 3.3.2.3.

## 3.3.2 Legacy support: BLOBs, and where to put files?

Use Configuration mechanisms where possible; this enables all the features,
including schema checking, network storage, and so on.

### 3.3.2.1 Raw Files (Text and Binary)
You may need to access the entire content of a file as a single String or byte array. mConfig provides two specialized formats for this purpose: `text_file` and `binary_file`.

**Reading a text file as a single String:**
By using the `text_file` format, the entire file content is read into a single entry with an empty key `""`.

```java
try (ConfigFactory factory = ConfigFactoryBuilder.create("myCompany", "myApplication")
        .setFeature(ConfigFeature.FILE_FORMAT_READING_PRIORITIES, List.of("text_file"))
        .build())
    {
    Configuration cfg = factory.getConfig("myTextFile");
    String content = cfg.getString("");
    }
```

**Reading a binary file as a byte array:**
The `binary_file` format works similarly but provides the content as a byte array.

```java
try (ConfigFactory factory = ConfigFactoryBuilder.create("myCompany", "myApplication")
        .setFeature(ConfigFeature.FILE_FORMAT_READING_PRIORITIES, List.of("binary_file"))
        .build())
    {
    Configuration cfg = factory.getConfig("myBinaryFile");
    byte[] content = cfg.getBytes("");
    }
```

### 3.3.2.2 Hierarchical BLOBs
In modern formats like JSON and YAML, binary data can be part of the hierarchical structure.

**JSON (Base64):**
If a `ConfigSchema` defines a key as type `BYTES`, mConfig will automatically decode a Base64-encoded string in a JSON file.

**YAML (!!binary):**
YAML supports binary data natively using the `!!binary` tag. mConfig will correctly retrieve these as byte arrays.

```java
byte[] data = cfg.getBytes("server/certificate");
```

### 3.3.2.3 Legacy BLOBs
The second fallback for supporting legacy applications is that you can get
filesystem paths for a given Scope. If there are several for the same Scope,
mConfigUtil will prioritize the most specific entry, and prefer those which
exist already over those which would need to be created.

```Java
Path localPath = ConfigUtil.whereToPutMyFiles(configFactory, ConfigScope.USER, false);
```

But please, consider using regular mConfig functionality instead where possible.
