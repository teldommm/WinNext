#pragma once
#include <android/log.h>
#include <dlfcn.h>
#include <sys/stat.h>
#include <unistd.h>
#include <cerrno>
#include <cstdlib>
#include <string>
#include <adrenotools/driver.h>

namespace renderer {

inline bool driverDirectory(const std::string& path, int mode) {
    struct stat status{};
    return stat(path.c_str(), &status) == 0 && S_ISDIR(status.st_mode) &&
           access(path.c_str(), mode) == 0;
}

// Both the query and renderer open independent loaders. Only the renderer
// supplies redirect configuration or publishes its driver environment.
inline void* openCustomDriver(const char* driverPath, const char* libraryName,
                              const char* nativeLibDir, const char* redirectDir = nullptr) {
    if (!driverPath || !*driverPath || !libraryName || !*libraryName || !nativeLibDir || !*nativeLibDir)
        return nullptr;
    std::string name(libraryName);
    if (name == "." || name == ".." || name.find_first_of("/\\") != name.npos)
        return nullptr;
    std::string directory(driverPath);
    if (directory.back() != '/') directory += '/';
    struct stat driver{};
    if (!driverDirectory(nativeLibDir, R_OK | X_OK) ||
        stat((directory + name).c_str(), &driver) != 0 || !S_ISREG(driver.st_mode))
        return nullptr;

    const std::string temp = directory + "temp";
    struct stat status{};
    if ((mkdir(temp.c_str(), S_IRWXU | S_IRWXG) != 0 && errno != EEXIST) ||
        lstat(temp.c_str(), &status) != 0 || !S_ISDIR(status.st_mode) ||
        access(temp.c_str(), R_OK | W_OK | X_OK) != 0) {
        __android_log_print(ANDROID_LOG_ERROR, "WinLite_Renderer",
                            "Cannot create or access Vulkan driver temp directory: %s", temp.c_str());
        return nullptr;
    }

    std::string redirect = redirectDir ? redirectDir : "";
    int features = ADRENOTOOLS_DRIVER_CUSTOM;
    if (!redirect.empty()) {
        if (redirect.front() != '/' || !driverDirectory(redirect, R_OK | X_OK)) {
            __android_log_print(ANDROID_LOG_WARN, "WinLite_Renderer", "Invalid Vulkan redirect directory");
            return nullptr;
        }
        if (redirect.back() != '/') redirect += '/';
        features |= ADRENOTOOLS_DRIVER_FILE_REDIRECT;
    }
    return adrenotools_open_libvulkan(RTLD_LOCAL | RTLD_NOW, features, temp.c_str(),
            nativeLibDir, directory.c_str(), libraryName,
            redirect.empty() ? nullptr : redirect.c_str(), nullptr);
}

inline void* openAdrenotoolsDriver(const char* driverPath, const char* libraryName,
                                  const char* nativeLibDir) {
    if (!driverPath || !libraryName || !nativeLibDir) return nullptr;
    setenv("ADRENOTOOLS_DRIVER_PATH", driverPath, 1);
    setenv("ADRENOTOOLS_DRIVER_NAME", libraryName, 1);
    setenv("ADRENOTOOLS_HOOKS_PATH", nativeLibDir, 1);
    const char* redirect = getenv("ADRENOTOOLS_REDIRECT_DIR");
    if (!redirect || !*redirect) unsetenv("ADRENOTOOLS_DRIVER_FILE_REDIRECT");
    auto* handle = openCustomDriver(driverPath, libraryName, nativeLibDir, redirect);
    if (!handle) {
        __android_log_print(ANDROID_LOG_ERROR, "WinLite_Renderer", "Cannot open custom Vulkan driver");
    }
    return handle;
}

} // namespace renderer
