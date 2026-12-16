#include "companion.h"

#include "container/container_rules.h"

#include <cctype>
#include <filesystem>
#include <fstream>
#include <string>
#include <system_error>
#include <utility>
#include <vector>

namespace winlite::launch {
namespace {

namespace fs = std::filesystem;

bool startsWithPath(const fs::path& path, const fs::path& root) {
    auto value = path.begin();
    for (auto part = root.begin(); part != root.end(); ++part, ++value) {
        if (value == path.end() || *value != *part) return false;
    }
    return true;
}

std::size_t depth(const fs::path& path) {
    std::size_t count = 0;
    for (auto part = path.begin(); part != path.end(); ++part) {
        if (!part->empty()) ++count;
    }
    return count;
}

std::string parentCommand(std::string_view path) {
    std::size_t slash = path.size();
    while (slash > 0 && path[slash - 1] != '/' && path[slash - 1] != '\\') --slash;
    if (slash == 0) return {};
    const bool root = slash == 1 || (slash == 3 && path[1] == ':');
    return std::string(path.substr(0, root ? slash : slash - 1));
}

std::string normalizeBackslashes(std::string value) {
    for (auto& character : value) {
        if (character == '/') character = '\\';
    }
    return value;
}

bool validRelativePath(std::string_view path) {
    if (path.size() < 4 || path.front() == '/') return false;
    for (const unsigned char character : path) {
        if (character < 32) return false;
        if (character == '\\' || character == ':' || character == '"' || character == '<' ||
            character == '>' || character == '|' || character == '?' || character == '*') return false;
    }
    // Decode UTF-8 to apply the same Windows control-character rule as the
    // previous UTF-16 implementation (U+007F..U+009F are rejected, others pass).
    for (std::size_t index = 0; index < path.size();) {
        const auto first = static_cast<unsigned char>(path[index]);
        unsigned int codepoint = 0;
        std::size_t length = 0;
        if (first < 0x80) { codepoint = first; length = 1; }
        else if ((first & 0xE0) == 0xC0) { codepoint = first & 0x1F; length = 2; }
        else if ((first & 0xF0) == 0xE0) { codepoint = first & 0x0F; length = 3; }
        else if ((first & 0xF8) == 0xF0) { codepoint = first & 0x07; length = 4; }
        else return false;
        if (index + length > path.size()) return false;
        for (std::size_t offset = 1; offset < length; ++offset) {
            const auto next = static_cast<unsigned char>(path[index + offset]);
            if ((next & 0xC0) != 0x80) return false;
            codepoint = (codepoint << 6) | (next & 0x3F);
        }
        if (codepoint >= 0xD800 && codepoint <= 0xDFFF) return false;
        if (length > 1 && (codepoint < (length == 2 ? 0x80u : length == 3 ? 0x800u : 0x10000u))) return false;
        if (codepoint < 32 || (codepoint >= 127 && codepoint <= 159)) return false;
        index += length;
    }
    std::string extension(path.substr(path.size() - 4));
    for (auto& character : extension) {
        if (character >= 'A' && character <= 'Z') character = char(character - 'A' + 'a');
    }
    return extension == ".exe";
}

} // namespace

std::optional<CompanionStage> stageCompanion(std::string_view driveCPath, std::string_view requested,
                                             std::string_view drives) {
    // NativeWindows.splitDrive normalizes separators and extracts a leading drive letter.
    std::string normalized(requested);
    for (auto& character : normalized) {
        if (character == '\\') character = '/';
    }
    bool hasDrive = false;
    std::string drive;
    std::string relative;
    if (normalized.size() >= 3 && normalized[1] == ':' && normalized[2] == '/') {
        char letter = normalized[0];
        if (letter >= 'A' && letter <= 'Z') letter = char(letter - 'A' + 'a');
        if (letter >= 'a' && letter <= 'z') {
            hasDrive = true;
            drive.assign(1, letter);
            relative = normalized.substr(3);
        }
    }

    std::error_code error;
    const fs::path cRoot = fs::canonical(fs::path(std::string(driveCPath)), error);
    if (error) return std::nullopt;
    const fs::path executable = fs::canonical(
            hasDrive && drive == "c" ? cRoot / fs::path(relative) : fs::path(std::string(requested)), error);
    if (error || !fs::is_regular_file(executable, error)) return std::nullopt;
    {
        std::ifstream readable(executable.string(), std::ios::binary);
        if (!readable) return std::nullopt;
    }

    std::string windowsDrive;
    fs::path root;
    if (startsWithPath(executable, cRoot)) {
        windowsDrive = "C";
        root = cRoot;
    } else {
        std::size_t bestDepth = 0;
        bool found = false;
        for (const auto& [storedLetter, mappingText] : winlite::container::parseDrives(drives)) {
            char letter = storedLetter.empty() ? '\0' : storedLetter[0];
            if (letter >= 'a' && letter <= 'z') letter = char(letter - 'a' + 'A');
            if (letter >= 'D' && letter <= 'Y') {
                std::error_code candidateError;
                const auto candidate = fs::canonical(fs::path(mappingText), candidateError);
                if (!candidateError && startsWithPath(executable, candidate)) {
                    const auto candidateDepth = depth(candidate);
                    if (!found || candidateDepth > bestDepth) {
                        found = true;
                        bestDepth = candidateDepth;
                        windowsDrive.assign(1, letter);
                        root = candidate;
                    }
                }
            }
        }
        if (!found) return std::nullopt;
    }

    const auto relativePath = executable.lexically_relative(root).generic_string();
    if (!validRelativePath(relativePath)) return std::nullopt;
    const auto command = windowsDrive + ":\\" + normalizeBackslashes(relativePath);
    const auto directory = parentCommand(command);
    const fs::path batch = cRoot / "windows/winlite-companion.bat";
    std::ofstream output(batch.string(), std::ios::binary | std::ios::trunc);
    if (!output) return std::nullopt;
    constexpr std::string_view script =
            "@echo off\r\nsetlocal DisableDelayedExpansion\r\n"
            "cd /d \"%WINLITE_COMPANION_DIR%\" || exit /b\r\n"
            "start \"\" \"%WINLITE_COMPANION_EXE%\"\r\n";
    output.write(script.data(), static_cast<std::streamsize>(script.size()));
    if (!output) return std::nullopt;
    return CompanionStage{"C:\\windows\\winlite-companion.bat", command, directory};
}

} // namespace winlite::launch
