# mConfig Windows Registry Module (JNR-FFI)

<!--
<script type="application/ld+json">
{
  "@context": "https://schema.org",
  "@type": "SoftwareSourceCode",
  "name": "mConfigWinRegistry",
  "description": "mConfig module providing native access to the Windows Registry using JNR-FFI. No custom native binaries required. Maps Registry keys to hierarchical mConfig structures.",
  "programmingLanguage": {
    "@type": "ComputerLanguage",
    "name": "Java",
    "url": "https://www.java.com"
  },
  "runtimePlatform": "Windows",
  "isPartOf": {
    "@type": "SoftwareApplication",
    "name": "mConfig",
    "url": "https://github.com/meta-bit/mconfig"
  },
  "keywords": "windows-registry, jnr-ffi, native-access"
}
</script>
-->

This module provides native access to the Windows Registry using JNR-FFI (Java Native Runtime - Foreign Function Interface).
It allows mConfig to read and discover configurations stored in the Windows Registry without requiring custom native binaries (DLLs), as JNR-FFI handles the native mapping dynamically.

## Features
- Native access to Windows Registry APIs (`advapi32.dll`) via JNR-FFI.
- No custom native build required; uses standard Windows system libraries.
- Automatic module discovery via `ServiceLoader` and JPMS.
- Support for common Registry types: `REG_SZ`, `REG_DWORD`, `REG_MULTI_SZ`, etc.
- Recursive reading of Registry keys into hierarchical mConfig structures.

## Dependencies

This module relies on the **JNR-FFI** ecosystem:
- `jnr-ffi`: The core abstraction for native calls.
- `jffi`: The low-level native interface.
- `asm`: Used by JNR for dynamic bytecode generation of native stubs.

While these dependencies increase the runtime classpath size (approximately 1.5 MB),
they eliminate the need for maintaining a separate C build pipeline for this module.

## Build Requirements

- **JDK 11+**: Standard Java development kit.
- **Maven**: Standard build tool used for the project.

No special toolchains (like MinGW) are required for this module, 
as it does not contain custom C code.

## Runtime Behavior

### Platform Detection
At runtime, the module asks `PlatformDetection` (in `org.metabit.platform.support.config.facts`; before 0.9.2
`PlatformDetector`) whether the program really runs on Windows. It checks the platform itself, not the `os` fact,
since a registry only exists on a real Windows.
- **On Windows**: The module initializes and registers itself as a `ConfigStorage` provider for `USER` (HKCU) and `HOST` (HKLM) scopes.
- **On Non-Windows**: The module gracefully and silently disables itself during the `init()` phase. No native libraries are loaded, and no registry calls are attempted, ensuring stability on Linux, macOS, and other systems.

### Configuration Discovery
The module automatically discovers configurations by enumerating subkeys under the defined base path (default: `Software\<CompanyName>\<ApplicationName>\`).
Feature `WINDOWS_REGISTRY_BASE_PATH` changes it; before 0.9.0 it was named `REGISTRY_BASE_PATH`, which still works,
with a deprecation WARNING.

### One registry module only
This module (module ID `source-winregistry`, storage `registry`) and `mConfigWinRegistryJNI` (module ID
`source-winregistry-jni`, storage `registryjni`) share the capability `windows-registry`. With both on the class
path, mConfig uses neither and logs a WARNING (since 0.9.0). Remove one, or set
`DISABLED_MODULE_IDS=source-winregistry-jni` to use this one.

## Security and Stability

### Secrets and Memory Safety

The Windows Registry is **not** a secure store by design; its security is primarily controlled by Windows Access Control Lists (ACLs). However, mConfig provides **Memory Safety** for Registry data within the JVM:

- **Schema-Driven Secrets**: If a Registry key is marked as a `SECRET` in the [mConfig Schema](../mConfigSchema), the library ensures that sensitive data is handled using byte arrays instead of immutable `String` objects wherever possible.
- **Wiping**: When the configuration is closed, mConfig's `erase()` lifecycle clears any internal buffers holding Registry data to minimize the window of exposure in the JVM heap.
- **Best Practice**: Use the Registry for general settings, and prefer dedicated secret managers for highly sensitive credentials.

When accessing entries you know to be secrets, 
especially LSA Secrets (under the registry path `HKEY_LOCAL_MACHINE\Security\Policy\Secrets`),
declare those keys as `SECRET` in the mConfig Schema, and use provided erase methods to clear sensitive data from memory
right after use.

### Permissions
The module operates with the permissions of the JVM process. It primarily focuses on read operations to provide configuration data to the application.

### Comparison with JNI Module
Compared to the `mConfigWinRegistryJNI` module:
- **Pros**: Easier to build and distribute (no DLLs to manage/sign), higher portability across Windows architectures (x86, x64, ARM64 handled by JNR).
- **Cons**: Larger dependency footprint and slightly higher memory usage due to the JNR runtime.

For environments where binary size is critical or external dependencies are restricted, the JNI-based module (`mConfigWinRegistryJNI`) is recommended as a lightweight alternative.
Caveats regarding DLL signing apply to the JNI module. (This one has no DLLs, so no signing concerns)
