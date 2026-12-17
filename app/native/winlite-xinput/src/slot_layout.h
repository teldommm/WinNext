#pragma once
#include <cstddef>
#include <cstdint>

namespace winlite::xinput::layout {
inline constexpr uint32_t MagicLow = 0x4c4e4957, MagicHigh = 0x31455449;
inline constexpr uint32_t Major = 1, FileBytes = 4096, HeaderBytes = 256;
inline constexpr uint32_t CopyBytes = 128, Copies = 4, JournalLength = 256, Slots = 4;
inline constexpr size_t FormatWord = 2, FileSizeWord = 4, HeaderSizeWord = 5;
inline constexpr size_t CopySizeWord = 6, CopyCountWord = 7, JournalWord = 8, SlotWord = 9;
inline constexpr size_t InstanceWord = 10, RetiredWord = 12, WriterPidWord = 13, PublishedWord = 17;
inline constexpr size_t CopyWords = CopyBytes / sizeof(uint32_t) - 1;
inline constexpr size_t Publication = 0, Flags = 1, Unplugs = 2, Buttons = 4, Axis = 15;
inline constexpr size_t ButtonCount = 11, AxisCount = 8;
inline constexpr uint32_t Connected = 1;

constexpr size_t copyOffset(uint32_t publication) noexcept {
    return (HeaderBytes + (publication % Copies) * CopyBytes) / sizeof(uint32_t);
}
}
