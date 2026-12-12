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

## Edge cases when reading (since 0.9.0)

File content and file names come from outside the program, so the storage reads defensively:

- **Size limit.** A file larger than `FILE_MAX_SIZE` (default 16 MiB) is refused as a whole: a WARNING naming
  the file (never its content) and a `SOURCE_UNAVAILABLE` event with detail code `FS_DISCOVERY_FILE_TOO_LARGE`.
  Lower layers supply its values; there is no partial layer. The limit is enforced while reading, not by asking for
  the size first, so a file that grows meanwhile cannot pass it. Raise it in code
  (`setFeature(ConfigFeature.FILE_MAX_SIZE, …)`) for larger files; runtime settings and the component's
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
