# StealthRoot

**An LSPosed module that hides su/root, root-manager apps, and chosen folders under the root directory from the apps you pick - built on the Modern Xposed API (libxposed API 102 / LSPosed 2.x).**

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

Which **apps** get any of this is chosen in **LSPosed Manager → Modules → StealthRoot → Scope** - exactly like HideMyDevice, Shamiko, or any other LSPosed module. StealthRoot's own in-app UI controls *what* is hidden and *which packages/paths* are on the list, not *who* it applies to.

## Requirements

- Android 8.1 (API 27) or newer
- Root: Magisk, KernelSU, KernelSU Next, or APatch (Zygisk/its equivalent enabled)
- **LSPosed 2.x** implementing the Modern (libxposed) module API, `minApiVersion >= 101`. Frameworks that only speak the old `XposedBridge` API can't load this module - that's a hard requirement of targeting API 102, not a bug.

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
└── java/com/sagar/stealthroot/
    ├── StealthRootModule.kt   XposedModule entry point - one per hooked process
    ├── hooks/
    │   ├── FileHider.kt       su binaries + custom folders (java.io.File)
    │   ├── PackageHider.kt    Magisk/KernelSU/APatch package hiding
    │   ├── BuildPropHider.kt  Build.TAGS / FINGERPRINT best-effort patch
    │   └── MountHider.kt      /proc/mounts line filtering
    ├── config/
    │   ├── HiderConfig.kt     Settings shape + defaults, shared by UI and hooks
    │   └── Prefs.kt           Read/write bridge (SharedPreferences ↔ XSharedPreferences)
    └── ui/
        ├── MainActivity.kt    Feature toggles, hidden-package/-folder lists
        └── AboutActivity.kt
```

1. StealthRoot's own app writes your settings as an ordinary `SharedPreferences` file.
2. The `xposedsharedprefs` flag in `AndroidManifest.xml` tells LSPosed to make that one file world-readable - the module never calls the (now-forbidden on modern Android) `MODE_WORLD_READABLE` itself.
3. When a scoped app starts, LSPosed loads `StealthRootModule`, which reads those settings once via the legacy-but-still-supported `de.robv.android.xposed.XSharedPreferences`, then installs only the hooks you've enabled, scoped to only the paths/packages you've listed.

## Known limitations

Read this before relying on it for anything that matters:

- **Java-only.** Every hook here operates on `java.io.File`, `PackageManager`, `BufferedReader`, and `android.os.Build`. Native code that calls `open()`/`stat()`/`access()`/`readdir()` directly, or that reads `/proc` via raw syscalls, is invisible to this module entirely. Fully defeating that needs a kernel/Zygisk-side component (systemless hosts-style hiding, like your `Stealth-AdBlock-KSU`/`RootFileHider` projects already touch on) - a good next milestone, not something Xposed hooking alone can do.
- **`Build.TAGS`/`FINGERPRINT` patch is best-effort.** If the caller's code treated the field as a compile-time constant, this patch changes nothing for that specific call site. It's a bonus layer, not a guarantee - that's also why it's off by default.
- **Mount filtering is blunt.** It filters *every* `BufferedReader.readLine()` call in the hooked process, since there's no cheap way to know which file backs an arbitrary reader from pure Java. It won't truncate streams (see the code comment in `MountHider.kt`), but it can also strip an unrelated line of text that happens to contain a word like "magisk". Turn it on per-app, not globally.
- **No live "is it actually loaded" indicator yet.** The Modern API no longer injects a module into its own process, so the old self-hook trick for an in-app status banner doesn't work anymore. The real fix is the separate [`libxposed/service`](https://github.com/libxposed/service) listener API - not wired up in this first version. For now, check **LSPosed Manager → Modules → StealthRoot** directly, and watch `adb logcat` for the `"StealthRoot active in …"` line this module logs per process.
- **This is a scaffold, not a finished, device-tested module.** It's written against the documented Modern API (`io.github.libxposed:api:102.0.0`) and LSPosed 2.x's wiki, but libxposed is a genuinely new, fast-moving API family - double-check method signatures against the AAR/javadoc Gradle actually resolves, and test on a real device before trusting it with an app that matters.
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

- [ ] Wire up `libxposed/service` for a real "loaded in this app" status instead of the static setup banner
- [ ] Zygisk/native companion for hiding from non-Java checks (mount namespace, raw syscalls)
- [ ] Per-app feature overrides (e.g. mount filtering only for app X) instead of one global config
- [ ] Hide `/proc/[pid]/maps` entries that reference injected libraries
- [ ] Unit tests for `FileHider`'s path-matching logic
- [ ] App icon that isn't a placeholder vector

## License

MIT - see [LICENSE](LICENSE).
