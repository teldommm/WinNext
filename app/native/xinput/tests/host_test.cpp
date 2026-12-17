#include "../src/slot_view.h"
#include <cassert>
#include <iostream>
#include <limits>
#include <thread>

using namespace winlite::xinput;
using namespace winlite::xinput::layout;

void testPad() {
    Snapshot words{};
    constexpr uint16_t expected[]{
        0x1000, 0x2000, 0x4000, 0x8000, 0x0100, 0x0200, 0x0020, 0x0010, 0x0400, 0x0040, 0x0080,
    };
    for (size_t button = 0; button < ButtonCount; ++button) {
        words[Buttons + button] = 3;
        assert(pressed(words) == (1u << button));
        assert(mapPad(words, pressed(words), true).buttons == expected[button]);
        assert(mapPad(words, pressed(words), false).buttons == (expected[button] & ~Guide));
        words[Buttons + button] = 4;
    }

    words = {};
    Counts seen{};
    seen[0] = 0xfffffffe;
    words[Buttons + 1] = 1;
    seen[2] = 3;
    words[Buttons + 2] = 4;
    words[Buttons + 3] = 2;
    assert(missedTaps(words, seen) == ((1 << 0) | (1 << 3)));

    words[Axis] = uint32_t(-32768);
    words[Axis + 1] = uint32_t(std::numeric_limits<int32_t>::min());
    words[Axis + 2] = 50000;
    words[Axis + 3] = 32767;
    words[Axis + 4] = 300;
    words[Axis + 5] = uint32_t(-1);
    words[Axis + 6] = uint32_t(-1);
    words[Axis + 7] = 1;
    const auto pad = mapPad(words, 0, false);
    assert(pad.lx == -32768 && pad.ly == 32767 && pad.rx == 32767 && pad.ry == -32767);
    assert(pad.lt == 255 && pad.rt == 0 && pad.buttons == (0x0004 | 0x0002));
}

void testKeysAndRumble() {
    KeyReader keys;
    Pad pad{0x1000, 31, 0, -20001, 20001, 0, 0};
    const auto expect = [&](uint16_t virtualKey, uint16_t flags) {
        const auto key = keys.next(pad, 2);
        assert(key && key->key == virtualKey && key->flags == flags && key->user == 2);
    };
    expect(0x5800, 1);
    expect(0x5806, 1);
    expect(0x5824, 1);
    assert(!keys.next(pad, 2));
    pad.lx = 20001;
    expect(0x5824, 2);
    expect(0x5825, 1);
    pad = {};
    expect(0x5800, 2);
    expect(0x5806, 2);
    expect(0x5825, 2);
    assert(!keys.next(pad, 2));

    Rumble rumble;
    const auto flush = [&](bool enabled, uint64_t time) {
        const auto due = rumble.due(enabled, time);
        if (due) {
            rumble.sent = *due;
            rumble.sentAt = time;
            rumble.sentValid = true;
        }
        return due;
    };
    assert(!flush(true, 0));
    rumble.wanted = {0x1234, 0xabcd};
    assert(flush(true, 0) == rumble.wanted);
    const std::array<uint8_t, 12> packet{14, 'W', 'X', 'R', '1', 2, 0x34, 0x12, 0xcd, 0xab, 0xb8, 0x0b};
    assert(rumblePacket(2, rumble.wanted) == packet);
    assert(!flush(true, 1499));
    assert(flush(true, 1500) == rumble.wanted);
    rumble.wanted = {1, 2};
    assert(!flush(true, 1507));
    assert(flush(true, 1508) == rumble.wanted);
    assert(flush(false, 1509) == Motors{});
    assert(!flush(true, 1510));
    assert(flush(true, 1517) == rumble.wanted);
    assert(parsePort(L"1") == 1 && parsePort("65535") == 65535);
    assert(parsePort("65536") == RumblePort && parsePort("123abc") == RumblePort);
}

void testSnapshots() {
    std::array<uint32_t, FileBytes / sizeof(uint32_t)> words{};
    const auto put = [&](size_t i, uint32_t value, std::memory_order order = std::memory_order_relaxed) {
        std::atomic_ref(words[i]).store(value, order);
    };
    words[0] = MagicLow;
    words[1] = MagicHigh;
    words[FormatWord] = Major;
    words[FileSizeWord] = FileBytes;
    words[HeaderSizeWord] = HeaderBytes;
    words[CopySizeWord] = CopyBytes;
    words[CopyCountWord] = Copies;
    words[JournalWord] = JournalLength;
    words[SlotWord] = 2;
    words[InstanceWord] = 0x89abcdef;
    words[InstanceWord + 1] = 0x12345678;
    SlotView view{words.data()};
    assert(view.valid(2) && !view.valid(1) && !view.retired());
    assert(view.instance() == 0x1234567889abcdef);
    const auto publish = [&](uint32_t number) {
        const auto offset = copyOffset(number);
        const auto sequence = view.load(offset);
        put(offset, sequence + 1);
        std::atomic_thread_fence(std::memory_order_seq_cst);
        for (size_t i = 0; i < CopyWords; ++i) put(offset + 1 + i, number);
        put(offset, sequence + 2, std::memory_order_release);
        put(PublishedWord, number, std::memory_order_release);
    };

    constexpr uint32_t iterations = 100000;
    std::thread writer([&] {
        for (uint32_t number = 1; number <= iterations; ++number) publish(number);
    });
    uint32_t previous = 0;
    do {
        Snapshot snapshot;
        if (!view.snapshot(snapshot)) continue;
        const auto number = snapshot[Publication];
        assert(number >= previous);
        for (const auto word : snapshot) assert(word == number);
        previous = number;
    } while (previous < iterations);
    writer.join();
    put(RetiredWord, 1, std::memory_order_release);
    assert(view.retired());
}

int main() {
    testPad();
    testKeysAndRumble();
    testSnapshots();
    std::cout << "Direct XInput host tests passed\n";
}
