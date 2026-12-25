#include "save_manager.h"

#include <algorithm>
#include <chrono>
#include <cstdint>
#include <filesystem>
#include <fstream>
#include <iterator>
#include <optional>
#include <string>
#include <string_view>
#include <system_error>
#include <utility>

#include "storage/files/save_archive.h"
#include "save_rules.h"

namespace save {
namespace {

namespace fs = std::filesystem;
namespace archive = files::zip;

std::string readFile(const fs::path& path) {
    std::ifstream input(path.string(), std::ios::binary);
    if (!input) return {};
    return {std::istreambuf_iterator<char>(input), std::istreambuf_iterator<char>()};
}

bool endsWithZip(std::string_view name) {
    if (name.size() < 4) return false;
    const auto suffix = name.substr(name.size() - 4);
    return suffix[0] == '.' &&
           (suffix[1] == 'z' || suffix[1] == 'Z') &&
           (suffix[2] == 'i' || suffix[2] == 'I') &&
           (suffix[3] == 'p' || suffix[3] == 'P');
}

void appendEscaped(std::string& output, std::string_view value) {
    static constexpr char hex[] = "0123456789abcdef";
    output.push_back('"');
    for (const unsigned char character : value) {
        switch (character) {
        case '"': output += "\\\""; break;
        case '\\': output += "\\\\"; break;
        case '\b': output += "\\b"; break;
        case '\f': output += "\\f"; break;
        case '\n': output += "\\n"; break;
        case '\r': output += "\\r"; break;
        case '\t': output += "\\t"; break;
        default:
            if (character < 0x20) {
                output += "\\u00";
                output.push_back(hex[character >> 4]);
                output.push_back(hex[character & 15]);
            } else {
                output.push_back(static_cast<char>(character));
            }
        }
    }
    output.push_back('"');
}

void appendUtf8(std::string& output, std::uint32_t codepoint) {
    if (codepoint <= 0x7F) {
        output.push_back(static_cast<char>(codepoint));
    } else if (codepoint <= 0x7FF) {
        output.push_back(static_cast<char>(0xC0 | (codepoint >> 6)));
        output.push_back(static_cast<char>(0x80 | (codepoint & 0x3F)));
    } else if (codepoint <= 0xFFFF) {
        output.push_back(static_cast<char>(0xE0 | (codepoint >> 12)));
        output.push_back(static_cast<char>(0x80 | ((codepoint >> 6) & 0x3F)));
        output.push_back(static_cast<char>(0x80 | (codepoint & 0x3F)));
    } else {
        output.push_back(static_cast<char>(0xF0 | (codepoint >> 18)));
        output.push_back(static_cast<char>(0x80 | ((codepoint >> 12) & 0x3F)));
        output.push_back(static_cast<char>(0x80 | ((codepoint >> 6) & 0x3F)));
        output.push_back(static_cast<char>(0x80 | (codepoint & 0x3F)));
    }
}

class JsonReader {
    std::string_view text;
    std::size_t position = 0;

    void whitespace() {
        while (position < text.size() &&
               (text[position] == ' ' || text[position] == '\t' ||
                text[position] == '\r' || text[position] == '\n')) {
            ++position;
        }
    }

    bool consume(char character) {
        whitespace();
        if (position >= text.size() || text[position] != character) return false;
        ++position;
        return true;
    }

    static bool hexDigit(char character, int& digit) {
        if (character >= '0' && character <= '9') digit = character - '0';
        else if (character >= 'a' && character <= 'f') digit = character - 'a' + 10;
        else if (character >= 'A' && character <= 'F') digit = character - 'A' + 10;
        else return false;
        return true;
    }

    bool unicodeEscape(std::uint32_t& value) {
        if (position + 4 > text.size()) return false;
        value = 0;
        for (int index = 0; index < 4; ++index) {
            int digit = 0;
            if (!hexDigit(text[position + static_cast<std::size_t>(index)], digit)) return false;
            value = (value << 4) | static_cast<std::uint32_t>(digit);
        }
        position += 4;
        return true;
    }

    bool string(std::string& output) {
        whitespace();
        if (position >= text.size() || text[position] != '"') return false;
        ++position;
        while (position < text.size()) {
            const char character = text[position++];
            if (character == '"') return true;
            if (static_cast<unsigned char>(character) < 0x20) return false;
            if (character != '\\') {
                output.push_back(character);
                continue;
            }
            if (position >= text.size()) return false;
            const char escape = text[position++];
            switch (escape) {
            case '"': output.push_back('"'); break;
            case '\\': output.push_back('\\'); break;
            case '/': output.push_back('/'); break;
            case 'b': output.push_back('\b'); break;
            case 'f': output.push_back('\f'); break;
            case 'n': output.push_back('\n'); break;
            case 'r': output.push_back('\r'); break;
            case 't': output.push_back('\t'); break;
            case 'u': {
                std::uint32_t codepoint = 0;
                if (!unicodeEscape(codepoint)) return false;
                if (codepoint >= 0xD800 && codepoint <= 0xDBFF) {
                    if (position + 2 <= text.size() &&
                        text[position] == '\\' && text[position + 1] == 'u') {
                        position += 2;
                        std::uint32_t low = 0;
                        if (!unicodeEscape(low)) return false;
                        if (low >= 0xDC00 && low <= 0xDFFF) {
                            codepoint = 0x10000 + ((codepoint - 0xD800) << 10) + (low - 0xDC00);
                        } else {
                            codepoint = 0xFFFD;
                        }
                    } else {
                        codepoint = 0xFFFD;
                    }
                } else if (codepoint >= 0xDC00 && codepoint <= 0xDFFF) {
                    codepoint = 0xFFFD;
                }
                appendUtf8(output, codepoint);
                break;
            }
            default: return false;
            }
        }
        return false;
    }

    bool value(int depth = 0) {
        if (depth > 64) return false;
        whitespace();
        if (position >= text.size()) return false;
        const char character = text[position];
        if (character == '"') {
            std::string ignored;
            return string(ignored);
        }
        if (character == '{') {
            ++position;
            whitespace();
            if (consume('}')) return true;
            for (;;) {
                std::string key;
                if (!string(key) || !consume(':') || !value(depth + 1)) return false;
                whitespace();
                if (position < text.size() && text[position] == ',') { ++position; continue; }
                return consume('}');
            }
        }
        if (character == '[') {
            ++position;
            whitespace();
            if (consume(']')) return true;
            for (;;) {
                if (!value(depth + 1)) return false;
                whitespace();
                if (position < text.size() && text[position] == ',') { ++position; continue; }
                return consume(']');
            }
        }
        if (text.substr(position, 4) == "true") { position += 4; return true; }
        if (text.substr(position, 5) == "false") { position += 5; return true; }
        if (text.substr(position, 4) == "null") { position += 4; return true; }
        if (character == '-' || (character >= '0' && character <= '9')) {
            while (position < text.size()) {
                const char current = text[position];
                if ((current >= '0' && current <= '9') || current == '-' || current == '+' ||
                    current == '.' || current == 'e' || current == 'E') {
                    ++position;
                } else break;
            }
            return true;
        }
        return false;
    }

public:
    explicit JsonReader(std::string_view input) : text(input) {}

    bool roots(std::vector<std::string>& output) {
        if (!consume('{')) return false;
        whitespace();
        if (consume('}')) return true;
        for (;;) {
            std::string key;
            if (!string(key) || !consume(':')) return false;
            whitespace();
            if (key == "roots" && position < text.size() && text[position] == '[') {
                ++position;
                whitespace();
                if (!consume(']')) {
                    for (;;) {
                        whitespace();
                        if (position < text.size() && text[position] == '"') {
                            std::string root;
                            if (!string(root)) return false;
                            output.emplace_back(std::move(root));
                        } else if (!value()) {
                            return false;
                        }
                        whitespace();
                        if (position < text.size() && text[position] == ',') { ++position; continue; }
                        if (!consume(']')) return false;
                        break;
                    }
                }
            } else if (!value()) {
                return false;
            }
            whitespace();
            if (position < text.size() && text[position] == ',') { ++position; continue; }
            return consume('}');
        }
    }
};

std::vector<std::string> loadSaveRoots(std::string_view directory, std::string_view profile) {
    if (profile.empty()) return {};
    const auto content = readFile(fs::path(std::string(directory)) / "save.json");
    if (content.empty()) return {};
    std::vector<std::string> parsed;
    if (!JsonReader(content).roots(parsed)) return {};
    std::vector<std::string> roots;
    const fs::path profilePath{std::string(profile)};
    for (auto& root : parsed) {
        const fs::path relative(root);
        if (root.empty() || relative.is_absolute() || root.find('\0') != std::string::npos ||
            std::any_of(relative.begin(), relative.end(), [](const auto& part) {
                return part == ".." || part == ".";
            })) continue;
        std::error_code error;
        if (fs::exists(profilePath / root, error)) roots.push_back(std::move(root));
    }
    return roots;
}

bool saveSaveMap(std::string_view directory, std::string_view game,
                 const std::vector<std::string>& roots) {
    try {
        const fs::path root{std::string(directory)};
        std::error_code error;
        fs::create_directories(root, error);
        if (error) return false;
        std::string json;
        json += "{\n  \"game\": ";
        appendEscaped(json, game);
        json += ",\n  \"roots\": [";
        for (std::size_t index = 0; index < roots.size(); ++index) {
            json += index == 0 ? "\n    " : ",\n    ";
            appendEscaped(json, roots[index]);
        }
        if (!roots.empty()) json += '\n';
        json += "  ],\n  \"updatedAt\": ";
        const auto now = std::chrono::duration_cast<std::chrono::milliseconds>(
                std::chrono::system_clock::now().time_since_epoch()).count();
        json += std::to_string(now);
        json += "\n}";
        std::ofstream output((root / "save.json").string(), std::ios::binary | std::ios::trunc);
        if (!output) return false;
        output.write(json.data(), static_cast<std::streamsize>(json.size()));
        return static_cast<bool>(output);
    } catch (const std::exception&) {
        return false;
    }
}

std::vector<std::string> discoverRoots(std::string_view profile, std::string_view game,
                                       std::string_view executable, std::string_view wmClass) {
    try {
        std::error_code error;
        if (profile.empty() || !fs::is_directory(fs::path(std::string(profile)), error)) return {};
        return archive::discoverSave(profile, game, executable, wmClass);
    } catch (const std::exception&) {
        return {};
    }
}

std::optional<std::vector<std::string>> scopedRoots(const BackupRequest& request) {
    if (request.ownProfile || request.kind == BackupKind::BeforeRestore) return std::nullopt;
    auto roots = getSaveRoots(request.backupDirectory, request.profile, request.game,
                              request.executable, request.wmClass);
    return scopeRoots(false, roots, request.profile);
}

void prune(std::string_view directory, BackupKind kind, int keep, std::string_view protect) {
    const auto kindName = kind == BackupKind::Automatic ? "auto"
            : kind == BackupKind::BeforeRestore ? "before-restore" : "manual";
    const auto names = listBackups(directory);
    const fs::path protectedPath = protect.empty()
            ? fs::path{} : fs::path(std::string(protect)).lexically_normal();
    int kept = 0;
    for (const auto& name : names) {
        if (backupKind(name) != kindName) continue;
        const fs::path candidate = fs::path(std::string(directory)) / name;
        if (!protect.empty() && candidate.lexically_normal() == protectedPath) continue;
        if (kept++ < keep) continue;
        std::error_code error;
        fs::remove(candidate, error);
    }
}

} // namespace

std::vector<std::string> listBackups(std::string_view directory) {
    std::vector<std::pair<std::string, fs::file_time_type>> entries;
    std::error_code error;
    fs::directory_iterator iterator(fs::path(std::string(directory)), error);
    if (error) return {};
    for (const auto& entry : iterator) {
        const auto name = entry.path().filename().string();
        if (!endsWithZip(name)) continue;
        std::error_code statusError;
        if (!fs::is_regular_file(entry.symlink_status(statusError))) continue;
        std::error_code timeError;
        auto modified = fs::last_write_time(entry.path(), timeError);
        if (timeError) modified = fs::file_time_type::min();
        entries.emplace_back(name, modified);
    }
    std::stable_sort(entries.begin(), entries.end(),
                     [](const auto& left, const auto& right) { return left.second > right.second; });
    std::vector<std::string> names;
    names.reserve(entries.size());
    for (auto& entry : entries) names.push_back(std::move(entry.first));
    return names;
}

std::vector<std::string> getSaveRoots(std::string_view directory, std::string_view profile,
                                      std::string_view game, std::string_view executable,
                                      std::string_view wmClass) {
    auto roots = loadSaveRoots(directory, profile);
    if (!roots.empty()) return roots;
    return rediscoverSaveRoots(directory, profile, game, executable, wmClass);
}

std::vector<std::string> rediscoverSaveRoots(std::string_view directory, std::string_view profile,
                                             std::string_view game, std::string_view executable,
                                             std::string_view wmClass) {
    auto roots = discoverRoots(profile, game, executable, wmClass);
    if (!roots.empty()) saveSaveMap(directory, game, roots);
    return roots;
}

BackupResult backupImpl(const BackupRequest& request) {
    BackupResult result;
    if (request.profile.empty()) {
        result.error = "No save folder yet: start the game once";
        return result;
    }
    std::error_code error;
    if (!fs::is_directory(fs::path(request.profile), error)) {
        result.error = "Wine profile not found";
        return result;
    }
    const auto scoped = scopedRoots(request);
    const bool wholeProfile = !scoped.has_value() && !request.ownProfile;
    if (request.kind == BackupKind::Automatic && wholeProfile) {
        result.error = "No per-game save location detected";
        return result;
    }
    const fs::path directory{std::string(request.backupDirectory)};
    std::error_code directoryError;
    if (!fs::exists(directory, directoryError) && !fs::create_directories(directory, directoryError)) {
        result.wholeProfile = wholeProfile;
        result.error = "Could not create backup folder";
        return result;
    }
    const std::string prefix = request.kind == BackupKind::Automatic ? "auto_"
            : request.kind == BackupKind::BeforeRestore ? "before-restore_" : "";
    const auto output = directory / uniqueBackupFileName(request.backupDirectory, prefix, request.timestamp);
    const std::vector<std::string> roots = scoped ? *scoped : std::vector<std::string>{};
    try {
        const bool skipUnchanged = request.kind == BackupKind::Automatic &&
                                   !listBackups(request.backupDirectory).empty();
        const int count = archive::backupSave(request.profile, roots, output.string(), skipUnchanged,
                                              request.kind != BackupKind::BeforeRestore);
        if (count < 0) {
            result.error = "No changes since the last backup";
            return result;
        }
        if (count == 0) {
            result.wholeProfile = wholeProfile;
            result.noData = true;
            result.error = "No save files to back up";
            return result;
        }
        if (request.kind == BackupKind::Automatic) {
            prune(request.backupDirectory, request.kind, 5, request.protectedArchive);
        } else if (request.kind == BackupKind::BeforeRestore) {
            prune(request.backupDirectory, request.kind, 3, request.protectedArchive);
        }
        result.ok = true;
        result.path = output.string();
        result.fileCount = count;
        result.wholeProfile = wholeProfile;
        return result;
    } catch (const std::exception& exception) {
        result.error = exception.what();
        return result;
    }
}

BackupResult backup(const BackupRequest& request) {
    try {
        return backupImpl(request);
    } catch (const std::exception& exception) {
        BackupResult result;
        result.error = exception.what();
        return result;
    }
}

RestoreResult restore(const RestoreRequest& request) {
    RestoreResult result;
    std::error_code error;
    if (request.archive.empty() || !fs::is_regular_file(fs::path(request.archive), error)) {
        result.error = "No backup found";
        return result;
    }
    try {
        std::vector<std::string> roots;
        if (request.sharedProfile) {
            // Cached maps and fuzzy name matches are hints, not authority to replace shared files.
            roots = archive::discoverSave(request.profile, request.game, request.executable, request.wmClass, true);
            if (roots.empty()) {
                result.error = "No exact game folder found in the shared profile";
                return result;
            }
        } else if (!request.ownProfile) {
            const auto discovered = getSaveRoots(request.backupDirectory, request.profile,
                                                 request.game, request.executable, request.wmClass);
            const auto scoped = scopeRoots(false, discovered, request.profile);
            if (scoped) roots = *scoped;
        }
        result.fileCount = archive::restoreSave(request.profile, roots, request.archive,
                                                request.backupDirectory, request.sharedProfile);
        result.ok = true;
        return result;
    } catch (const std::exception& exception) {
        result.error = exception.what();
        return result;
    }
}

int renameBackupDirectory(std::string_view backupsRoot, std::string_view oldName,
                          std::string_view newName) {
    const fs::path root{std::string(backupsRoot)};
    const fs::path from = root / directoryName(oldName);
    const fs::path to = root / directoryName(newName);
    std::error_code error;
    if (!fs::is_directory(from, error)) return 0;
    const auto fromName = from.filename().string();
    const auto toName = to.filename().string();
    auto lower = [](std::string value) {
        for (auto& character : value) {
            if (character >= 'A' && character <= 'Z') character = static_cast<char>(character - 'A' + 'a');
        }
        return value;
    };
    if (lower(fromName) == lower(toName)) return 0;
    if (fs::exists(to, error)) return 2;
    fs::rename(from, to, error);
    return error ? 3 : 1;
}

} // namespace save
