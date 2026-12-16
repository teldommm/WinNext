#pragma once

#include <cstdint>
#include <array>

namespace winlite::launch {

// Stable IDs shared with the Android launch adapter.
enum class PreparationStep : int32_t {
    SaveProfiles = 0,
    WinePrefix = 1,
    Graphics = 2,
    DirectAudio = 3,
    AudioRegistry = 4,
    DisplayRegistry = 5,
    ClearTemporary = 6,
    OpenGlDriver = 7,
    LaunchEnvironment = 8,
    CreateEnvironment = 9,
    SharedMemory = 10,
    NativeX11 = 11,
    PrepareAudio = 12,
    SurfaceFormat = 13,
    GuestLauncher = 14,
    Translator = 15,
    SteamLaunch = 16,
    VulkanPacer = 17,
    XInput = 18,
    Companion = 19,
};

enum class RollbackAction : int32_t {
    CloseXInput = 1,
    StopEnvironment = 2,
};

// Immutable plans are shared by all sessions. Rollback skips unacquired handles.
inline constexpr std::array preparationOrder{
    PreparationStep::SaveProfiles,
    PreparationStep::WinePrefix,
    PreparationStep::Graphics,
    PreparationStep::DirectAudio,
    PreparationStep::AudioRegistry,
    PreparationStep::DisplayRegistry,
    PreparationStep::ClearTemporary,
    PreparationStep::OpenGlDriver,
    PreparationStep::LaunchEnvironment,
    PreparationStep::CreateEnvironment,
    PreparationStep::SharedMemory,
    PreparationStep::NativeX11,
    PreparationStep::PrepareAudio,
    PreparationStep::SurfaceFormat,
    PreparationStep::GuestLauncher,
    PreparationStep::Translator,
    PreparationStep::SteamLaunch,
    PreparationStep::VulkanPacer,
    PreparationStep::XInput,
    PreparationStep::Companion,
};
inline constexpr std::array rollbackOrder{
    RollbackAction::CloseXInput, RollbackAction::StopEnvironment
};

constexpr bool enabled(PreparationStep step, bool directAudio) {
    return directAudio || step != PreparationStep::DirectAudio;
}

} // namespace winlite::launch
