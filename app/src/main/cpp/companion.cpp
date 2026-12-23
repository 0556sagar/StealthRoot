// Roadmap: "Zygisk/native companion for non-Java checks (mount namespace, raw syscalls)".
//
// This is a SCAFFOLD, not a finished, device-tested module - see README.md's own "not something
// Xposed hooking alone can do" note and app/src/main/res/values/strings.xml's
// about_body/native_companion_* strings, which this file's behavior is meant to match.
//
// What this does and doesn't cover:
//  - Covers: hiding su/Magisk/module *mounts* from a hooked app's own mount namespace before it
//    starts, which no Java hook can see (FileHider/MountHider only ever see calls that actually
//    reach the JVM; a native open()/stat() or a raw mountinfo read never does).
//  - Does NOT cover raw syscall interception in general, or anything in postAppSpecialize - by
//    the time an app's own code runs, its mount namespace is already set; this only acts in the
//    pre-specialize window while the process still has zygote's privilege.
//  - Relies on a Zygisk-compatible root solution (Magisk, KernelSU + Zygisk Next or its own
//    built-in Zygisk, or APatch) actually loading this module - see
//    ui/NativeCompanionInstaller.kt for how it gets placed under /data/adb/modules in the first
//    place, which an ordinary app cannot do without root.
//
// zygisk.hpp is vendored unmodified from github.com/topjohnwu/zygisk-module-sample
// (module/jni/zygisk.hpp, (c) 2022-2023 John "topjohnwu" Wu, ISC-style license explicitly
// permitting this - see the header's own banner comment: "DO NOT MODIFY ANY CODE IN THIS
// HEADER"). Re-fetch it from that repo if Zygisk's API version ever moves past
// ZYGISK_API_VERSION 5.

#include <sys/types.h>
#include "zygisk.hpp"

#include <algorithm>
#include <android/log.h>
#include <cerrno>
#include <cstdint>
#include <cstring>
#include <fstream>
#include <limits>
#include <sstream>
#include <string>
#include <sys/mount.h>
#include <unistd.h>
#include <vector>

#define LOG_TAG "StealthRootZygisk"
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

namespace {

// Same prefs file config/Prefs.kt writes to (HiderConfig.PREFS_NAME = "stealth_root_prefs"),
// read directly off disk here since the companion runs as root and this process is never
// granted a Context to call SharedPreferences through normally.
constexpr const char *kConfigPath =
    "/data/data/com.sagar.stealthroot/shared_prefs/stealth_root_prefs.xml";
constexpr const char *kModulePackage = "com.sagar.stealthroot";

// ---- wire protocol between preAppSpecialize (not yet root) and companionHandler (true root) ----
// request:  u16 length-prefixed package name (AppSpecializeArgs::nice_name)
// response: u8 flags, then - only if kFlagExtraPaths is set - u16 count followed by that many
//           u16 length-prefixed path strings.
constexpr uint8_t kFlagForceDenylistUnmount = 1u << 0;
constexpr uint8_t kFlagExtraPaths = 1u << 1;

bool writeAll(int fd, const void *buf, size_t n) {
    auto p = static_cast<const char *>(buf);
    while (n > 0) {
        ssize_t w = write(fd, p, n);
        if (w < 0) {
            if (errno == EINTR) continue;
            return false;
        }
        if (w == 0) return false;
        p += w;
        n -= static_cast<size_t>(w);
    }
    return true;
}

bool readAll(int fd, void *buf, size_t n) {
    auto p = static_cast<char *>(buf);
    while (n > 0) {
        ssize_t r = read(fd, p, n);
        if (r < 0) {
            if (errno == EINTR) continue;
            return false;
        }
        if (r == 0) return false;
        p += r;
        n -= static_cast<size_t>(r);
    }
    return true;
}

bool writeString(int fd, const std::string &s) {
    if (s.size() > std::numeric_limits<uint16_t>::max()) return false;
    auto len = static_cast<uint16_t>(s.size());
    return writeAll(fd, &len, sizeof(len)) && (len == 0 || writeAll(fd, s.data(), len));
}

bool readString(int fd, std::string *out) {
    uint16_t len = 0;
    if (!readAll(fd, &len, sizeof(len))) return false;
    out->resize(len);
    return len == 0 || readAll(fd, out->data(), len);
}

// ---- tiny, dependency-free SharedPreferences-XML reader (companion/root side only) ----
// Android's SharedPreferences XML is simple and predictable enough (one element per pref, no
// nesting beyond <set>) that a real XML parser isn't worth adding as a native dependency just
// for this one file. Handles exactly the shapes config/Prefs.kt writes:
//   <boolean name="k" value="true" />
//   <string name="k">v</string>
//   <set name="k"><string>v</string>...</set>

std::string slurp(const std::string &path) {
    std::ifstream in(path, std::ios::binary);
    if (!in) return {};
    std::ostringstream ss;
    ss << in.rdbuf();
    return ss.str();
}

std::string xmlUnescape(const std::string &s) {
    std::string out;
    out.reserve(s.size());
    for (size_t i = 0; i < s.size(); ++i) {
        if (s[i] == '&') {
            auto semi = s.find(';', i + 1);
            if (semi != std::string::npos && semi - i <= 6) {
                std::string entity = s.substr(i + 1, semi - i - 1);
                if (entity == "amp") { out.push_back('&'); i = semi; continue; }
                if (entity == "lt") { out.push_back('<'); i = semi; continue; }
                if (entity == "gt") { out.push_back('>'); i = semi; continue; }
                if (entity == "quot") { out.push_back('"'); i = semi; continue; }
                if (entity == "apos") { out.push_back('\''); i = semi; continue; }
            }
        }
        out.push_back(s[i]);
    }
    return out;
}

bool xmlBoolPref(const std::string &xml, const std::string &key, bool defaultValue) {
    const std::string needle = "name=\"" + key + "\"";
    auto pos = xml.find(needle);
    if (pos == std::string::npos) return defaultValue;
    auto tagEnd = xml.find('>', pos);
    auto valuePos = xml.find("value=\"", pos);
    if (valuePos == std::string::npos || (tagEnd != std::string::npos && valuePos > tagEnd)) {
        return defaultValue;
    }
    valuePos += 7; // strlen("value=\"")
    return valuePos + 5 <= xml.size() && xml.compare(valuePos, 5, "true\"") == 0;
}

std::string xmlRawBlock(const std::string &xml, const std::string &tag, const std::string &key) {
    const std::string needle = "<" + tag + " name=\"" + key + "\"";
    auto start = xml.find(needle);
    if (start == std::string::npos) return {};
    auto contentStart = xml.find('>', start);
    if (contentStart == std::string::npos) return {};
    contentStart++;
    auto end = xml.find("</" + tag + ">", contentStart);
    if (end == std::string::npos) return {};
    return xml.substr(contentStart, end - contentStart);
}

std::vector<std::string> xmlStringSet(const std::string &xml, const std::string &key) {
    std::vector<std::string> out;
    std::string block = xmlRawBlock(xml, "set", key);
    size_t pos = 0;
    while (true) {
        auto start = block.find("<string>", pos);
        if (start == std::string::npos) break;
        start += 8; // strlen("<string>")
        auto end = block.find("</string>", start);
        if (end == std::string::npos) break;
        out.push_back(xmlUnescape(block.substr(start, end - start)));
        pos = end + 9; // strlen("</string>")
    }
    return out;
}

// Per-app overrides are stored (see config/AppOverride.kt's `encode`) as single strings shaped
// "pkg|key=val;key=val;...". Only "native=0"/"native=1" matters here - every other key belongs
// to the Java-side hooks and has no native-companion equivalent.
bool overridesNativeMount(const std::string &xml, const std::string &pkg, bool *outValue) {
    for (const auto &entry : xmlStringSet(xml, "per_app_overrides")) {
        auto bar = entry.find('|');
        if (bar == std::string::npos || entry.compare(0, bar, pkg) != 0) continue;
        size_t pos = bar + 1;
        while (pos < entry.size()) {
            auto semi = entry.find(';', pos);
            size_t end = (semi == std::string::npos) ? entry.size() : semi;
            if (end - pos == 8 && entry.compare(pos, 7, "native=") == 0) {
                char v = entry[pos + 7];
                if (v == '1' || v == '0') {
                    *outValue = (v == '1');
                    return true;
                }
            }
            if (semi == std::string::npos) break;
            pos = semi + 1;
        }
        return false;
    }
    return false;
}

std::string unescapeMountInfo(const std::string &s) {
    std::string out;
    out.reserve(s.size());
    for (size_t i = 0; i < s.size(); ++i) {
        if (s[i] == '\\' && i + 3 < s.size()) {
            if (s.compare(i + 1, 3, "040") == 0) { out.push_back(' '); i += 3; continue; }
            if (s.compare(i + 1, 3, "011") == 0) { out.push_back('\t'); i += 3; continue; }
            if (s.compare(i + 1, 3, "012") == 0) { out.push_back('\n'); i += 3; continue; }
            if (s.compare(i + 1, 3, "134") == 0) { out.push_back('\\'); i += 3; continue; }
        }
        out.push_back(s[i]);
    }
    return out;
}

// Extracts field index 4 (0-based mount point) from a /proc/self/mountinfo line without
// allocating a vector of all fields.
bool extractMountPoint(const std::string &line, std::string *outMountPoint) {
    size_t pos = 0;
    for (int field = 0; field < 4; ++field) {
        pos = line.find(' ', pos);
        if (pos == std::string::npos) return false;
        while (pos < line.size() && line[pos] == ' ') ++pos;
    }
    if (pos >= line.size()) return false;
    size_t end = line.find(' ', pos);
    if (end == std::string::npos) end = line.size();
    *outMountPoint = unescapeMountInfo(line.substr(pos, end - pos));
    return true;
}

bool isSameOrSubpath(const std::string &mountPoint, std::string base) {
    while (base.size() > 1 && base.back() == '/') base.pop_back();
    if (mountPoint == base) return true;
    return mountPoint.size() > base.size() &&
           mountPoint.compare(0, base.size(), base) == 0 &&
           mountPoint[base.size()] == '/';
}

// Lazily unmounts every /proc/self/mountinfo entry under one of `extraPaths` - covers
// HiderConfig.hiddenPaths (the user's own custom path list), which is specific to StealthRoot
// and has no way of being known to a root solution's own built-in denylist/unmount logic.
void unmountExtraPaths(const std::vector<std::string> &extraPaths) {
    if (extraPaths.empty()) return;
    std::ifstream mountinfo("/proc/self/mountinfo");
    if (!mountinfo) return;

    std::vector<std::string> targets;
    std::string line;
    std::string mountPoint;
    while (std::getline(mountinfo, line)) {
        if (!extractMountPoint(line, &mountPoint)) continue;
        for (const auto &base : extraPaths) {
            if (isSameOrSubpath(mountPoint, base)) {
                targets.push_back(mountPoint);
                break;
            }
        }
    }
    // Deepest path first, so unmounting a parent never invalidates a still-pending child target.
    std::sort(targets.begin(), targets.end(),
              [](const std::string &a, const std::string &b) { return a.size() > b.size(); });
    for (const auto &target : targets) {
        if (umount2(target.c_str(), MNT_DETACH) != 0) {
            LOGW("umount2(%s) failed: %s", target.c_str(), strerror(errno));
        }
    }
}

// Runs in the root companion daemon process (REGISTER_ZYGISK_COMPANION below), NOT in the app
// process itself - this is the one place in this file that genuinely has root, which is why the
// config file is read here rather than passed down from the Kotlin/Java side.
void companionHandler(int fd) {
    std::string pkg;
    if (!readString(fd, &pkg)) {
        close(fd);
        return;
    }

    std::string xml = slurp(kConfigPath);
    bool masterEnabled = xmlBoolPref(xml, "master_enabled", true);
    bool globalNativeMount = xmlBoolPref(xml, "native_mount_hiding", false);
    bool perAppValue = false;
    bool nativeMount = overridesNativeMount(xml, pkg, &perAppValue) ? perAppValue : globalNativeMount;

    uint8_t flags = 0;
    std::vector<std::string> extraPaths;
    if (masterEnabled && nativeMount) {
        flags |= kFlagForceDenylistUnmount;
        extraPaths = xmlStringSet(xml, "hidden_paths");
        if (extraPaths.size() > std::numeric_limits<uint16_t>::max()) {
            extraPaths.resize(std::numeric_limits<uint16_t>::max());
        }
        if (!extraPaths.empty()) flags |= kFlagExtraPaths;
    }

    if (!writeAll(fd, &flags, sizeof(flags))) {
        close(fd);
        return;
    }
    if (flags & kFlagExtraPaths) {
        auto count = static_cast<uint16_t>(extraPaths.size());
        if (writeAll(fd, &count, sizeof(count))) {
            for (const auto &path : extraPaths) {
                if (!writeString(fd, path)) break;
            }
        }
    }
    close(fd);
}

} // namespace

class StealthRootZygiskModule : public zygisk::ModuleBase {
public:
    void onLoad(zygisk::Api *moduleApi, JNIEnv *moduleEnv) override {
        api = moduleApi;
        env = moduleEnv;
    }

    void preAppSpecialize(zygisk::AppSpecializeArgs *args) override {
        if (args->nice_name == nullptr) return;
        const char *chars = env->GetStringUTFChars(args->nice_name, nullptr);
        std::string pkg(chars != nullptr ? chars : "");
        if (chars != nullptr) env->ReleaseStringUTFChars(args->nice_name, chars);
        if (pkg.empty() || pkg == kModulePackage) return;

        int fd = api->connectCompanion();
        if (fd < 0) return;

        uint8_t flags = 0;
        std::vector<std::string> extraPaths;
        bool ok = writeString(fd, pkg) && readAll(fd, &flags, sizeof(flags));
        if (ok && (flags & kFlagExtraPaths)) {
            uint16_t count = 0;
            ok = readAll(fd, &count, sizeof(count));
            for (uint16_t i = 0; ok && i < count; i++) {
                std::string path;
                ok = readString(fd, &path);
                if (ok) extraPaths.push_back(std::move(path));
            }
        }
        close(fd);
        if (!ok) return;

        if (flags & kFlagForceDenylistUnmount) {
            // The framework-provided mechanism (see the Option enum in zygisk.hpp): unmounts
            // every Magisk/module mount regardless of normal denylist-enforcement status. This
            // covers mounts StealthRoot has no knowledge of at all, which hand-rolled
            // /proc/self/mountinfo parsing here never could.
            api->setOption(zygisk::FORCE_DENYLIST_UNMOUNT);
        }
        // HiderConfig.hiddenPaths - StealthRoot's own custom path list - still needs manual
        // handling, since it's specific to this module and no root solution's own denylist
        // mechanism knows about it.
        unmountExtraPaths(extraPaths);
    }

private:
    zygisk::Api *api = nullptr;
    JNIEnv *env = nullptr;
};

REGISTER_ZYGISK_MODULE(StealthRootZygiskModule)
REGISTER_ZYGISK_COMPANION(companionHandler)
