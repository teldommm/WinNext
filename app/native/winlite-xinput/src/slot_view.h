#pragma once
#include "pad.h"
#include <atomic>

namespace winlite::xinput {
// The mapping is read-only. Individual 32-bit atomic loads never write, including on i386.
struct SlotView {
    const uint32_t* words{};
    uint32_t load(size_t index) const {
        return __atomic_load_n(words + index, __ATOMIC_ACQUIRE);
    }
    bool valid(unsigned slot) const {
        using namespace layout;
        if (load(0) != MagicLow || load(1) != MagicHigh) return false;
        std::atomic_thread_fence(std::memory_order_seq_cst);
        return load(FormatWord) == Major && load(FileSizeWord) >= FileBytes &&
               load(HeaderSizeWord) == HeaderBytes && load(CopySizeWord) == CopyBytes &&
               load(CopyCountWord) == Copies && load(JournalWord) == JournalLength &&
               load(SlotWord) == slot;
    }
    bool retired() const { return load(layout::RetiredWord) != 0; }
    uint64_t instance() const {
        return load(layout::InstanceWord) | (uint64_t(load(layout::InstanceWord + 1)) << 32);
    }
    bool snapshot(Snapshot& result, unsigned attempts = 64) const {
        using namespace layout;
        for (unsigned attempt = 0; attempt < attempts; ++attempt) {
            const auto publication = load(PublishedWord);
            const auto start = copyOffset(publication);
            const auto sequence = load(start);
            if (!(sequence & 1)) {
                // Both barriers also matter when the guest runs under an x86 emulator.
                std::atomic_thread_fence(std::memory_order_seq_cst);
                for (size_t word = 0; word < result.size(); ++word)
                    result[word] = load(start + 1 + word);
                std::atomic_thread_fence(std::memory_order_seq_cst);
                if (load(start) == sequence && result[Publication] == publication) return true;
            }
#if defined(__aarch64__) || defined(__arm64ec__)
            asm volatile("yield" ::: "memory");
#elif defined(__i386__) || defined(__x86_64__)
            asm volatile("pause" ::: "memory");
#endif
        }
        return false;
    }
};
static_assert(__atomic_always_lock_free(sizeof(uint32_t), nullptr));
}
