#pragma once

#include <string>
#include <string_view>
#include <vector>

#if defined(__GNUC__) || defined(__clang__)
#define SAVE_ARCHIVE_API __attribute__((visibility("default")))
#else
#define SAVE_ARCHIVE_API
#endif

namespace files::zip {

// C++ entry points around the existing save ZIP implementation. They keep the
// same behavior as the JNI wrappers and let WinLite Core own save management.
SAVE_ARCHIVE_API int backupSave(std::string_view profile,
                                       const std::vector<std::string>& roots,
                                       std::string_view output, std::string_view cache, bool skipUnchanged, bool rememberFingerprint);

SAVE_ARCHIVE_API int restoreSave(std::string_view profile,
                                        const std::vector<std::string>& roots,
                                        std::string_view input, std::string_view cache, bool restrictRoots);

SAVE_ARCHIVE_API std::vector<std::string> discoverSave(
        std::string_view profile, std::string_view name, std::string_view executable,
        std::string_view wmClass);

// Only retain previously trusted locations. ZIP names never authorize new roots.
SAVE_ARCHIVE_API std::vector<std::string> archivedRoots(
        std::string_view directory, const std::vector<std::string>& missing);

} // namespace files::zip
