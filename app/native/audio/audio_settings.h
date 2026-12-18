#pragma once

#include <string>
#include <string_view>

#include "common/entries.h"

namespace winlite::launch {

constexpr int AudioBufferStepBytes = 512;
constexpr int MaxAudioBufferBytes = 65536;
constexpr int MaxAudioLatencyMs = 120;

// Parsed ALSA buffer size (bytes, a multiple of 512) or 0 when the value is invalid.
int audioBufferSize(std::string_view value);
// Parsed PulseAudio latency (ms) or 0 when the value is invalid.
int audioLatencyMs(std::string_view value);

// Applies the ALSA/PulseAudio backend overrides for the selected audio driver.
void applyAudioOutput(Entries& env, std::string_view driver, std::string_view api,
                      std::string_view buffer, std::string_view latency);

} // namespace winlite::launch
