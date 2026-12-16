#pragma once

#include <optional>
#include <string>
#include <string_view>
#include <vector>

namespace winlite::wine {

using Rows = std::vector<std::vector<std::string>>;

Rows preparationPlan(std::string_view wrapper, std::string_view dxvkVersion,
                     std::string_view vkd3dVersion, std::string_view ddraw,
                     std::string_view components, std::string_view previousComponents,
                     bool firstBoot, bool arm64EC);

enum class RegistryUpdate { System, Component, Services, Joysticks, Audio };

Rows registryPlan(RegistryUpdate update, int option, std::string_view selection,
                  const std::vector<std::string>& libraries);

} // namespace winlite::wine
