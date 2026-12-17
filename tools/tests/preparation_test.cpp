#include "container/container_rules.h"
#include "graphics/graphics_config.h"
#include "launch/guest_launcher.h"
#include "session/game_session.h"
#include "wine/wine_prefix.h"

#include <algorithm>
#include <cassert>
#include <cstdlib>
#include <filesystem>
#include <unistd.h>
#include <string>
#include <vector>

using winlite::wine::Rows;

static bool contains(const Rows& rows, const std::vector<std::string>& row) {
    return std::ranges::find(rows, row) != rows.end();
}

static void winePreparation() {
    using winlite::wine::preparationPlan;
    const auto first = preparationPlan("dxvk+vkd3d", "2.3.1", "None", "cnc-ddraw",
                                       "directsound=1", "directsound=0", true, true);
    assert(first.front() == (std::vector<std::string>{
        "dxvk-2.3.1;vkd3d-None;cnc-ddraw", "C:\\windows\\syswow64\\ddraw.ini", "aarch64-windows"
    }));
    assert(contains(first, {"asset", "ddrawrapper/cnc-ddraw.tzst"}));
    assert(contains(first, {"restore", "d3d12.dll"}));
    assert(contains(first, {"content", "dxvk-2.3.1", "d8vk"}));
    assert(contains(first, {"component", "directsound", "1"}));

    const auto repeat = preparationPlan("dxvk+vkd3d", "2.3.1", "None", "cnc-ddraw",
                                        "directsound=1", "directsound=1", false, true);
    assert(repeat.front() == first.front());
    assert(!contains(repeat, {"component", "directsound", "1"}));

    const auto next = preparationPlan("dxvk", "2.4.1", "2.14.1", "wined3d", "", "", false, false);
    assert(next.front()[1].empty());
    assert(contains(next, {"restore", "ddraw.dll"}));
    assert(contains(next, {"content", "dxvk-2.4.1", ""}));
    assert(contains(next, {"content", "vkd3d-2.14.1", ""}));
}

static void registryPreparation() {
    using winlite::wine::RegistryUpdate;
    using winlite::wine::registryPlan;
    const auto overrides = registryPlan(RegistryUpdate::Component, 0, "directsound", {"dsound"});
    assert(contains(overrides, {"user", "remove", "Software\\Wine\\DllOverrides", "dsound", ""}));
    assert(std::ranges::count_if(overrides, [](const auto& row) { return row[1] == "removeKey"; }) == 2);
    const auto services = registryPlan(RegistryUpdate::Services, 2, "", {});
    assert(contains(services, {"system", "existingDword", "System\\ControlSet001\\Services\\winebus", "Start", "2"}));
    assert(contains(services, {"system", "existingDword", "System\\ControlSet002\\Services\\Ndis", "Start", "4"}));
    const auto joysticks = registryPlan(RegistryUpdate::Joysticks, 1, "", {});
    assert(joysticks.size() == 8);
    assert(std::ranges::all_of(joysticks, [](const auto& row) { return row[4] == "disabled"; }));
    assert(contains(registryPlan(RegistryUpdate::Audio, 0, "alsa-oboe", {}),
                    {"user", "string", "Software\\Wine\\Drivers", "Audio", "alsa"}));
    assert(registryPlan(RegistryUpdate::Audio, 0, "unknown", {}).empty());
}

static void graphicsFallback() {
    using winlite::graphics::applyVulkanDriver;
    winlite::Entries config;
    config.put("vulkanVersion", "1.3");
    config.put("blacklistedExtensions", "VK_EXT_sample");
    winlite::Entries env;
    env.put("ADRENOTOOLS_DRIVER_PATH", "/driver");
    assert(!applyVulkanDriver(env, config, true, "1.4.333", "1.3.241"));
    assert(env.get("ADRENOTOOLS_DRIVER_PATH") == "/driver");
    assert(env.get("WRAPPER_VK_VERSION") == "1.3.333");
    assert(applyVulkanDriver(env, config, true, "Unknown", "1.3.241"));
    assert(!env.has("ADRENOTOOLS_DRIVER_PATH"));
    assert(env.get("WRAPPER_VK_VERSION") == "1.3.241");
    assert(env.get("WRAPPER_EXTENSION_BLACKLIST") == "VK_EXT_sample");
}

static void translatorInstallation() {
    using namespace winlite::launch;
    assert(translatorInstallPlan(false, "1", "1", false, "", "", false, false) == InstallBox);
    assert(translatorInstallPlan(false, "1", "1", true, "", "", false, false) == 0);
    assert(translatorInstallPlan(true, "1", "1", true, "2", "2", true, false) == InstallFex);
    assert(translatorInstallPlan(true, "1", "2", true, "2", "3", true, true) == (InstallBox | InstallFex));
    assert(translatorInstallPlan(true, "1", "1", true, "2", "2", true, true) == 0);
}

static void containerAccess() {
    using namespace winlite::container;
    using namespace winlite::session;
    assert(containerIdFromDirectoryName("xuser", "xuser-002") == 2);
    assert(containerIdFromDirectoryName("xuser", "xuser-2147483648") == -1);

    constexpr int container = 123;
    assert(acquireContainerEdit(0));
    assert(openGameSession(container) == 0);
    assert(!gameSessionCommand(0, GameSessionCommand::StopOrphan, {}));
    assert(!acquireContainerEdit(container));
    releaseContainerEdit(0);
    assert(acquireContainerEdit(container));
    assert(!acquireContainerEdit(0));
    assert(!acquireContainerEdit(container));
    assert(openGameSession(container) == 0);
    releaseContainerEdit(container);

    const auto token = openGameSession(container);
    assert(token != 0);
    assert(!acquireContainerEdit(0));
    assert(!acquireContainerEdit(container));
    assert(acquireContainerEdit(container + 1));
    releaseContainerEdit(container + 1);
    assert(gameSessionCommand(token, GameSessionCommand::RequestStop, {}));
    assert(gameSessionCommand(token, GameSessionCommand::Drain, {}));
    assert(gameSessionCommand(token, GameSessionCommand::Release, {}));
    assert(acquireContainerEdit(container));
    releaseContainerEdit(container);
}

static void interruptedActivation() {
    namespace fs = std::filesystem;
    using namespace winlite::container;
    auto pattern = (fs::temp_directory_path() / "winlite-home-XXXXXX").string();
    const auto dir = mkdtemp(pattern.data());
    assert(dir);
    const fs::path home(dir);
    fs::create_directory(home / "xuser-1");
    fs::create_directory(home / "xuser-2");
    fs::create_directories(home / "xuser/data");
    fs::create_symlink("./xuser-1", home / "xuser.pending");
    const auto stale = home / ("xuser.pending." + std::to_string(getpid()) + ".0");
    fs::create_directory(stale);
    for (const auto name : {"xuser-2", "xuser-1", "xuser-2"}) {
        assert(activateContainerAlias(dir, "xuser", name) == ContainerAliasResult::Activated);
        assert(fs::equivalent(home / "xuser", home / name));
        assert(fs::is_directory(home / "xuser.legacy/data"));
        assert(fs::is_directory(stale) && fs::is_symlink(home / "xuser.pending"));
    }
    fs::remove(home / "xuser");
    fs::create_directories(home / "xuser/new");
    assert(activateContainerAlias(dir, "xuser", "xuser-1") == ContainerAliasResult::CleanupFailed);
    assert(fs::is_directory(home / "xuser/new") && fs::is_directory(home / "xuser.legacy/data"));
    fs::remove_all(home);
}

int main() {
    interruptedActivation();
    winePreparation();
    registryPreparation();
    graphicsFallback();
    translatorInstallation();
    containerAccess();
}
