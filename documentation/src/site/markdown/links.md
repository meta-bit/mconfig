---
description: "mConfig requirements (Java 8 for core, Java 11 for most modules), optional module dependencies, and the platform standards it follows."
---
# 6.4 Links
## Requirements and Dependencies

mConfig in its Java incarnation requires the Java JRE, version 8 or higher at core.
Most of its modules require Java JRE 11 and up.

Additional dependencies are introduced only by its optional modules.

* mConfigLoggingSlf4j depends on slf4j-api from the org.slf4j package, see slf4j.org

## References

mConfig is an original work by metabit, J.Wilkes.

Platform specific information was gathered from these sources:

* Linux
  * [XDG Base Directory Specification (freedesktop.org)](https://specifications.freedesktop.org/basedir-spec/basedir-spec-latest.html) - defines `$XDG_CONFIG_HOME` (`~/.config/`) and `$XDG_CONFIG_DIRS` (`/etc/xdg/`).
  * [Filesystem Hierarchy Standard (FHS)](https://refspecs.linuxfoundation.org/fhs.shtml) - defines `/etc`, `/etc/opt`, and `/usr/local/etc` system configuration directories.
* Windows
  * [Microsoft Learn: KNOWNFOLDERID (Known Folders)](https://learn.microsoft.com/en-us/windows/win32/shell/knownfolderid) - defines `FOLDERID_RoamingAppData` (`%APPDATA%`), `FOLDERID_LocalAppData` (`%LOCALAPPDATA%`), and `FOLDERID_ProgramData` (`%ProgramData%`). It also defines
    `FOLDERID_LocalAppDataLow` (`%USERPROFILE%\AppData\LocalLow`), which mConfig does not use: it is meant for
    processes running at low integrity.
  * [Microsoft Learn (previous versions): UAC file and registry virtualization](https://learn.microsoft.com/en-us/previous-versions/gg465066(v=msdn.10)) - standard users cannot write to installation folders such as `Program Files`; redirecting such writes (VirtualStore) is only a compatibility workaround for old programs. Background for the APPLICATION folder's trust note in [Security Model](security-model.md).
  * [Microsoft Learn: Structure of the Registry](https://learn.microsoft.com/en-us/windows/win32/sysinfo/structure-of-the-registry) - defines `HKEY_CURRENT_USER\Software` (user), `HKEY_LOCAL_MACHINE\Software` (host), and `Software\Policies` (GPO/policy).
* MacOS
  * [Apple Developer: File System Basics & Standard Directories](https://developer.apple.com/library/archive/documentation/FileManagement/Conceptual/FileSystemProgrammingGuide/FileSystemOverview/FileSystemOverview.html) - defines `~/Library/Application Support/`, `~/Library/Preferences/`, `/Library/Application Support/`, and `/Library/Preferences/`; [Table 1-3](https://developer.apple.com/library/archive/documentation/FileManagement/Conceptual/FileSystemProgrammingGuide/FileSystemOverview/FileSystemOverview.html#//apple_ref/doc/uid/TP40010672-CH2-SW1) names configuration files as Application Support content and asks apps not to create files in Preferences.
  * [Apple Developer: macOS Library Directory Details](https://developer.apple.com/library/archive/documentation/FileManagement/Conceptual/FileSystemProgrammingGuide/MacOSXDirectories/MacOSXDirectories.html#//apple_ref/doc/uid/TP40010672-CH10-101001-BCIGBDJF) - Table A-1: what belongs in each `Library` subdirectory.
  * [Homebrew: Formula Cookbook](https://docs.brew.sh/Formula-Cookbook) - configuration of installed packages in `$(brew --prefix)/etc` (`/opt/homebrew/etc` on Apple Silicon, `/usr/local/etc` on Intel).
* Android
  * [Android Developers: Data and file storage overview](https://developer.android.com/training/data-storage) - defines app-specific internal storage (`Context.getFilesDir()` / `/data/data/<package>/files/`) and scoped external storage (`Context.getExternalFilesDir()`).
