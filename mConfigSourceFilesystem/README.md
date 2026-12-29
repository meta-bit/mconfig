<!--
<script type="application/ld+json">
{
  "@context": "https://schema.org",
  "@type": "SoftwareSourceCode",
  "name": "mConfigSourceFilesystem",
  "description": "mConfig module for configuration files in the local filesystem: OS-specific search paths per scope, .d fragments, change detection, bounded reading.",
  "programmingLanguage": {
    "@type": "ComputerLanguage",
    "name": "Java",
    "url": "https://www.java.com"
  },
  "runtimePlatform": "Cross-platform",
  "isPartOf": {
    "@type": "SoftwareApplication",
    "name": "mConfig",
    "url": "https://github.com/meta-bit/mconfig"
  },
  "keywords": "configuration-files, search-paths, file-watching, size-limit"
}
</script>
-->

# mConfigSourceFilesystem

The mConfig storage for configuration files in the local filesystem (storage ID `files`). It searches the
operating system's usual directories for each scope, reads every format module on the class path, writes back
to the file a value came from, and watches the files for changes. Search paths per operating system: see
"How it Works" in the documentation.

A directory of your own is added with `FilesSource.directory(path).scope(scope).build()` and
`ConfigFactoryBuilder.addSource(…)` (since 0.9.0).

## Settings

The module's mConfig settings (features) are constants of `FilesystemFeatures`
(`org.metabit.platform.support.config.source.filesystem`); in the component file `mconfig.properties` and in
runtime settings they go by their names, which start with `FILES_`:

| Java constant                     | Name                                   | Purpose                                                       |
|-----------------------------------|----------------------------------------|---------------------------------------------------------------|
| `ADDITIONAL_RUNTIME_DIRECTORIES`  | `FILES_ADDITIONAL_RUNTIME_DIRECTORIES` | extra directories, `[SCOPE:]PATH`, RUNTIME scope by default   |
| `ADDITIONAL_USER_DIRECTORIES`     | `FILES_ADDITIONAL_USER_DIRECTORIES`    | extra directories, `[SCOPE:]PATH`, USER scope by default      |
| `NO_DEFAULT_DIRECTORIES`          | `FILES_NO_DEFAULT_DIRECTORIES`         | only the extra directories; code only                         |
| `MAX_SIZE`                        | `FILES_MAX_SIZE`                       | largest file read, 16 MiB; lower only from outside code; runtime setting `MCONFIG_RUNTIME_FILES_MAX_SIZE` |
| `HOST_CREATE_LOCATION`            | `FILES_HOST_CREATE_LOCATION`           | Linux: new HOST files in `/etc/opt/<company>/<app>` (`OPT`) or `/etc/<app>` (`ETC`) |
| `SYSTEMD_CONFIGURATION_DIRECTORY` | `FILES_SYSTEMD_CONFIGURATION_DIRECTORY` | Linux: read systemd's `$CONFIGURATION_DIRECTORY`, default true |

```java
ConfigFactoryBuilder.create("ACME", "demoApp")
        .setFeature(FilesystemFeatures.ADDITIONAL_RUNTIME_DIRECTORIES, List.of("HOST:/etc/demoapp"))
        .build();
```

Before 0.9.2 these were core settings in `ConfigFeature`, named without the prefix (`ADDITIONAL_USER_DIRECTORIES`,
`FILE_MAX_SIZE`, …). The old names still work in files, runtime settings and `setFeature(String, …)`, with a
deprecation WARNING, until 0.9.10. Details of each: "Config Features" in the documentation.

## Edge cases when reading (since 0.9.0)

File content and file names come from outside the program, so the storage reads defensively:

- **Size limit.** A file larger than `FILES_MAX_SIZE` (default 16 MiB) is refused as a whole: a WARNING naming
  the file (never its content) and a `SOURCE_UNAVAILABLE` event with detail code `FS_DISCOVERY_FILE_TOO_LARGE`.
  Lower layers supply its values; there is no partial layer. The limit is enforced while reading, not by asking for
  the size first, so a file that grows meanwhile cannot pass it. Raise it in code
  (`setFeature(FilesystemFeatures.MAX_SIZE, …)`) for larger files; runtime settings and the component's
  `mconfig.properties` may only lower it.
- **Regular files only**, after following links. A FIFO named like a configuration file would block the start
  forever, and a link to a device such as `/dev/zero` never ends; neither is configuration. Such entries, sockets
  included, are skipped with a WARNING and a `SOURCE_UNAVAILABLE` event (`FS_DISCOVERY_NOT_REGULAR_FILE`); in `.d`
  directories too. An entry swapped for one of these between the check and the open is not caught; whoever can do
  that controls the configuration anyway.
- **Schema files** (`<config>.mconfig-schema.json` in the schema directories) follow the same two rules and are
  decoded as UTF-8; a file that is not valid UTF-8 is skipped (`FS_DISCOVERY_INVALID_ENCODING`).
- **Names**: `..` in search paths derived from the environment is rejected; file names with control characters in
  `.d` directories are skipped (`FS_DISCOVERY_UNSAFE_NAME`).

JAR resources (`mConfigSourceJAR`) have no size limit: they ship with the program.
