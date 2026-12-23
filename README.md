# StealthRoot

**An LSPosed module that hides su/root, root-manager apps, and chosen folders under the root directory from the apps you pick - built on the Modern Xposed API (libxposed API 101 / LSPosed 2.x).**

## Why

Some apps (banking, some games, work-profile/EMM-managed apps) refuse to run, or report you to their backend, the moment they detect root. StealthRoot hooks the checks those apps actually make - "does `/system/bin/su` exist", "is Magisk/KernelSU installed", "does this folder exist" - and makes them come back negative, **only for the apps you tick in LSPosed Manager**. Everything else on the device is untouched.

## Features

| Feature | What it does | Default |
|---|---|---|
| Hide su binaries | `java.io.File` checks (`exists`, `canExecute`, `canRead`, `isFile`, …) return false for `/system/bin/su` and similar paths | On |
| Hide root-manager apps | `PackageManager` lookups (`getPackageInfo`, `getApplicationInfo`, `getInstalledPackages`, `getInstalledApplications`) drop Magisk / KernelSU / KernelSU Next / APatch / this module itself | On |
| Hide custom folders | Any absolute path you add (e.g. a stray recovery dump, a non-standard `/sdcard` folder, `/data/local/tmp`) is hidden the same way as su binaries | Add your own |
| Patch `Build.TAGS` / `FINGERPRINT` | Best-effort reflection patch so these read `release-keys` / `user` instead of `test-keys` / `userdebug` | Off (see limitations) |
| Filter `/proc/mounts` output | Strips magisk/ksu/apatch-looking lines out of `BufferedReader.readLine()` | Off (see limitations) |
| Filter `/proc/*/maps` output | Same idea as the mounts filter, but traced to readers actually opened on `/proc/self/maps`/`/proc/<pid>/maps` instead of filtering every reader | Off (see limitations) |
| Native mount hiding (Zygisk) | A bundled Zygisk companion unmounts Magisk/module mounts from a hooked app's mount namespace before it starts - the one thing no Java hook can see | Off; needs the companion installed separately (see below) |
| Per-app feature overrides | Pin any of the switches above on/off for one specific app instead of using the global switch for every hooked app | Add your own |

Which **apps** get any of this is chosen in **LSPosed Manager → Modules → StealthRoot → Scope** - exactly like HideMyDevice, Shamiko, or any other LSPosed module. StealthRoot's own in-app UI controls *what* is hidden and *which packages/paths/overrides* are on the list, not *who* it applies to.

### Native Zygisk companion

`cpp/companion.cpp` is a separate Zygisk module, built as an ordinary native library and bundled inside this same APK. It can't load itself the way the Xposed hooks do - Zygisk only loads modules that Magisk/KernelSU/APatch's own module manager has placed under `/data/adb/modules/<id>/zygisk/<abi>.so`. The app's **Native companion** card handles that: **Install / update companion** copies the already-built `.so` into a module directory as root (via `ui/NativeCompanionInstaller.kt`), then you reboot so Zygisk picks it up. Once loaded, it reads the same `stealth_root_prefs.xml` the Xposed side uses (including per-app overrides' `nativeMountHiding` field) and, for apps where that's turned on, asks the framework's own `FORCE_DENYLIST_UNMOUNT` option to unmount every Magisk/module mount from that app's mount namespace, plus lazily unmounts any of your own custom hidden paths that happen to be mount points. See the file's own header comment for exactly what it does and doesn't cover - it's a scaffold, not something exhaustively tested across Magisk/KernelSU/APatch yet.

## Requirements

- Android 8.1 (API 27) or newer
- Root: Magisk, KernelSU, KernelSU Next, or APatch (Zygisk/its equivalent enabled)
- **LSPosed 2.x** implementing the Modern (libxposed) module API, `minApiVersion >= 101`. Frameworks that only speak the old `XposedBridge` API can't load this module - that's a hard requirement of targeting API 101, not a bug.

## Installation

1. Build the APK (see below) or grab one from a GitHub Release / Actions run once CI is wired up.
2. Install it, then open **LSPosed Manager → Modules → StealthRoot**, enable it, and tick the apps you want root hidden from under **Scope**.
3. Open the **StealthRoot** app itself to review/add hidden packages and folders, and flip on the optional `Build.TAGS` or mount-filter features if you need them.
4. Force-stop (or reboot) the apps you scoped - settings and hooks are read once per process start.

## How it works

```
app/src/main/
├── resources/META-INF/xposed/
│   ├── java_init.list     Entry class, read by the Modern API loader
│   ├── module.prop        minApiVersion / targetApiVersion / staticScope
│   └── scope.list         Optional pre-ticked default scope (empty by default)
├── cpp/
│   ├── zygisk.hpp                 Vendored Zygisk module API (topjohnwu/zygisk-module-sample)
│   ├── companion.cpp              Native Zygisk module + root companion (mount hiding)
│   └── CMakeLists.txt
└── java/com/sagar/stealthroot/
    ├── StealthRootModule.kt   XposedModule entry point - one per hooked process
    ├── hooks/
    │   ├── FileHider.kt       su binaries + custom folders (java.io.File)
    │   ├── PackageHider.kt    Magisk/KernelSU/APatch package hiding
    │   ├── ProcessHider.kt    Runtime.exec / ProcessBuilder su checks
    │   ├── BuildPropHider.kt  Build.TAGS / FINGERPRINT best-effort patch
    │   ├── MountHider.kt      /proc/mounts line filtering
    │   └── MapsHider.kt       /proc/*/maps line filtering, traced to tagged readers
    ├── config/
    │   ├── HiderConfig.kt     Settings shape + defaults, shared by UI and hooks
    │   ├── AppOverride.kt     Per-app tri-state feature overrides + (de)serialization
    │   ├── HideRules.kt       Pure-JVM path/app visibility engine (see HideRulesTest.kt)
    │   └── Prefs.kt           Read/write bridge (SharedPreferences ↔ XSharedPreferences)
    └── ui/
        ├── MainActivity.kt           Feature toggles, hidden-package/-folder/override lists
        ├── StatusReporter.kt         Live "is it loaded" status via libxposed/service
        ├── PerAppOverrideDialog.kt   Tri-state editor for one package's AppOverride
        ├── NativeCompanionInstaller.kt / RootShell.kt   Install the Zygisk companion as root
        └── AboutActivity.kt
```

1. StealthRoot's own app writes your settings as an ordinary `SharedPreferences` file.
2. The `xposedsharedprefs` flag in `AndroidManifest.xml` tells LSPosed to make that one file world-readable - the module never calls the (now-forbidden on modern Android) `MODE_WORLD_READABLE` itself.
3. When a scoped app starts, LSPosed loads `StealthRootModule`, which reads those settings once via the legacy-but-still-supported `de.robv.android.xposed.XSharedPreferences`, then installs only the hooks you've enabled, scoped to only the paths/packages you've listed.

## Known limitations

Read this before relying on it for anything that matters:

- **Java-only, except the native companion.** Every hook except `cpp/companion.cpp` operates on `java.io.File`, `PackageManager`, `BufferedReader`, `Runtime.exec`/`ProcessBuilder`, and `android.os.Build`. Native code that calls `open()`/`stat()`/`access()`/`readdir()` directly, or that reads `/proc` via raw syscalls, is invisible to the Java hooks entirely. The Zygisk companion closes part of that gap (mount-namespace visibility specifically) but is itself a scaffold - see its own limitation note below.
- **`Build.TAGS`/`FINGERPRINT` patch is best-effort.** If the caller's code treated the field as a compile-time constant, this patch changes nothing for that specific call site. It's a bonus layer, not a guarantee - that's also why it's off by default.
- **Mount and maps filtering are different trade-offs, same underlying limitation.** `MountHider` filters *every* `BufferedReader.readLine()` call in the hooked process, since there's no cheap way to know which file backs an arbitrary reader from pure Java - it won't truncate streams, but it can strip an unrelated line that happens to contain a word like "magisk". `MapsHider` instead traces a reader back to a tagged `/proc/*/maps` `FileInputStream` via reflection on private ART/libcore fields before filtering anything, so it never touches an unrelated reader - but on an ART build where that reflection fails, it simply does nothing for that process (logged once) rather than falling back to blanket filtering. Turn either on per-app via the override system below, not globally.
- **Per-app overrides only cover the boolean feature switches**, not the hidden-packages/hidden-paths/allowed-folders lists - those already apply per hooked process via LSPosed Scope, so a true per-app *list* would be a bigger feature than what's implemented.
- **The native companion (`cpp/companion.cpp`) is its own scaffold inside a scaffold.** It's written against Zygisk API version 5 (`zygisk.hpp` vendored from `topjohnwu/zygisk-module-sample`) and relies on the framework's own `FORCE_DENYLIST_UNMOUNT` option plus manual `/proc/self/mountinfo` parsing for custom paths - neither has been exhaustively tested across Magisk vs. KernelSU (built-in Zygisk or Zygisk Next) vs. APatch, whose Zygisk implementations don't all behave identically. `ui/NativeCompanionInstaller.kt` also only installs for the device's *primary* ABI (the one the app is already running as), not every ABI the APK ships - fine on the overwhelming majority of real devices, but worth knowing.
- **The live status indicator (`StatusReporter.kt`) is written from public release notes for other Modern-API modules, not from `io.github.libxposed:service`'s own javadoc** - verify `XposedServiceHelper`'s exact method names against whatever version Gradle resolves before relying on it; it fails soft to the static setup banner if the API doesn't match. For now you can also check **LSPosed Manager → Modules → StealthRoot** directly, or watch `adb logcat` for the `"StealthRoot active in …"` line this module logs per process.
- **This is a scaffold, not a finished, device-tested module.** It's written against the documented Modern API (`io.github.libxposed:api:101.0.1`) and LSPosed 2.x's wiki, but libxposed is a genuinely new, fast-moving API family - double-check method signatures against the AAR/javadoc Gradle actually resolves, and test on a real device before trusting it with an app that matters.
- **Root-manager package names drift.** `com.topjohnwu.magisk`, `me.weishu.kernelsu`, `com.rifsxd.ksunext`, `me.bmax.apatch` are today's common ones - verify against what you actually have installed and add/remove from the app's own list.
- This does **not** stop an app from *successfully* gaining root if it asks for it - that grant/deny decision belongs to your root manager's own superuser prompt / deny-list. StealthRoot only hides root's *presence* from apps that merely check for it.

## Responsible use

Built to protect **your own privacy and compatibility on your own device** - letting apps that unreasonably refuse to run on rooted phones work anyway. Don't use it to defraud a service, to cheat in something with an actual anti-cheat/integrity system you agreed not to bypass, or to get around security controls that protect somebody *else's* system or data. That's on however it's used, not the code.

## Building from source

Requires JDK 17+ and the Android SDK (platform 35). Open the project in Android Studio (it will offer to generate the Gradle wrapper), or:

```bash
git clone https://github.com/0556sagar/StealthRoot.git
cd StealthRoot
gradle wrapper          # one-time, if gradlew isn't present yet
./gradlew assembleDebug   # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease # app/build/outputs/apk/release/app-release.apk
```

`.github/workflows/build.yml` builds both variants on every push/PR and publishes the release APK as a GitHub Release when you push a `v*` tag.

## Roadmap

### Done (verify before relying on them - see Known limitations above)

- [x] Wire up `libxposed/service` for a real "loaded in this app" status instead of the static setup banner - `ui/StatusReporter.kt`
- [x] Zygisk/native companion for hiding from non-Java checks (mount namespace, raw syscalls) - `cpp/companion.cpp`, covers mount namespace; raw syscalls beyond mounting are still out of scope, see below
- [x] Per-app feature overrides (e.g. mount filtering only for app X) instead of one global config - `config/AppOverride.kt`, `ui/PerAppOverrideDialog.kt`
- [x] Hide `/proc/[pid]/maps` entries that reference injected libraries - `hooks/MapsHider.kt`
- [x] Unit tests for `FileHider`'s path-matching logic - `config/HideRulesTest.kt` (the actual matching engine `FileHider` calls into)
- [x] App icon that isn't a placeholder vector - shield + keyhole glyph, with a themed-icon (`<monochrome>`) variant for Android 13+

### Upcoming

- [ ] Hide `/proc/[pid]/status`/`TracerPid` and other ptrace-based debugger-detection checks
- [ ] Spoof SELinux-enforcement checks (`getenforce`, `/sys/fs/selinux/enforce`)
- [ ] Optional masking of `Settings.Secure` developer-options/ADB flags some banking SDKs check
- [ ] Config profiles (export/import a JSON preset, e.g. "banking app" vs. "EMM profile")
- [ ] Built-in self-check page that runs a handful of known root-detection patterns against the current config and reports pass/fail
- [ ] Multi-ABI native-companion install (currently only installs for the device's primary ABI)
- [ ] Verify `StatusReporter`/`XposedServiceHelper` and the native companion's `FORCE_DENYLIST_UNMOUNT` path against real devices across Magisk/KernelSU/APatch, and replace the "scaffold" caveats above with confirmed behavior
- [ ] A documented reason hardware attestation / Play Integrity's hardware-backed checks are explicitly **out of scope** - Xposed/Zygisk hooking cannot defeat those, so this is here to stop issues asking for it

## License

MIT - see [LICENSE](LICENSE).
