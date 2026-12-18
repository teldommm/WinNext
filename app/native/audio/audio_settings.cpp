#include "audio_settings.h"

#include <charconv>
#include <string>

namespace winlite::launch {
namespace {

int positiveValue(std::string_view value, int maximum) {
    if (value.empty()) return 0;
    auto text = value;
    if (text.front() == '+') text.remove_prefix(1);
    if (text.empty()) return 0;
    int number = 0;
    auto result = std::from_chars(text.data(), text.data() + text.size(), number);
    if (result.ec != std::errc{} || result.ptr != text.data() + text.size()) return 0;
    return number >= 1 && number <= maximum ? number : 0;
}

} // namespace

int audioBufferSize(std::string_view value) {
    const int size = positiveValue(value, MaxAudioBufferBytes);
    return size % AudioBufferStepBytes == 0 ? size : 0;
}

int audioLatencyMs(std::string_view value) {
    return positiveValue(value, MaxAudioLatencyMs);
}

void applyAudioOutput(Entries& env, std::string_view driver, std::string_view api,
                      std::string_view buffer, std::string_view latency) {
    if (driver == "alsa-oboe") {
        if (api == "opensles") env.put("ALSA_USE_SLES", "1");
        else if (api == "aaudio") env.erase("ALSA_USE_SLES");
        const int size = audioBufferSize(buffer);
        if (size > 0) env.put("ALSA_BUFFER_SIZE", std::to_string(size));
    } else if (driver == "pulseaudio-oboe") {
        if (api == "opensles") env.put("PULSEAUDIO_API", "1");
        else if (api == "aaudio") env.put("PULSEAUDIO_API", "0");
        const int millis = audioLatencyMs(latency);
        if (millis > 0) env.put("PULSE_LATENCY_MSEC", std::to_string(millis));
    }
}

} // namespace winlite::launch
