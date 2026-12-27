#pragma once

#include <string>
#include <string_view>
#include <optional>
#include <vector>

#include "common/entries.h"

namespace launch {

inline constexpr std::string_view videoOverride = "WINE_DO_NOT_CREATE_DXGI_DEVICE_MANAGER";

std::string_view trim(std::string_view text);
std::string asciiLower(std::string_view text);
std::string_view fileName(std::string_view path);
bool videoOverrideDisabled(std::string_view value);
void clearDriverEnvironment(core::Entries& entries);
void applyDriver(core::Entries& entries, std::string_view driverDirectory, std::string_view fallbackLibraryPath,
                 std::string_view openGlDriver);
void addGuestDefaults(core::Entries& entries, std::string_view root, std::string_view home, std::string_view user,
                      std::string_view wineBin, std::string_view sharedMemorySocket,
                      std::string_view inputDirectory, std::string_view dns, std::string_view wrapperCache);
core::Entries configured(const core::Entries& container, const core::Entries* shortcut, bool automaticMesa);
std::vector<std::string> splitCommand(std::string_view command);
const char* emulator32(bool arm64, std::string_view selection);
void removeDisplayX(core::Entries& entries);

void configurePreloads(core::Entries& entries, const std::vector<std::string>& libraries,
                       const std::string* ssbs, const std::string* ssbsPreload);

bool pipelineCacheRequested(const core::Entries& entries, std::string_view wrapperCache);
void applyPipelineCache(core::Entries& entries, std::string_view wrapperCache, const std::string* directory);

std::optional<std::string> ssbsValue(bool supported, bool containerEnabled, std::string_view shortcut);
std::string cpuTopology(std::string_view cpus, bool sync);
// CPU affinity list parser compatible with Java Character.digit(char, 10).
// Returns nullopt for a malformed list; empty input means a zero mask.
std::optional<int> cpuMask(std::u16string_view cpus);

} // namespace launch
