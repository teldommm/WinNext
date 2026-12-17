#include "platform/owned_descriptor.h"

#include <unistd.h>

namespace winlite {

OwnedDescriptor::~OwnedDescriptor() {
    Reset();
}

void OwnedDescriptor::Reset(int replacement) noexcept {
    if (fd == replacement) return;
    const int previous = std::exchange(fd, replacement);
    if (previous >= 0) close(previous);
}

} // namespace winlite
