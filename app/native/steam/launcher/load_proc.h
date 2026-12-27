#pragma once

#include <windows.h>
#include <cstring>
#include <type_traits>

// Windows exports function addresses as FARPROC regardless of their signature.
template<class Fn>
Fn load_proc(HMODULE module, const char* name) {
    static_assert(std::is_pointer_v<Fn> && std::is_function_v<std::remove_pointer_t<Fn>>);
    const FARPROC address = GetProcAddress(module, name);
    if (!address) return nullptr;
    static_assert(sizeof(Fn) == sizeof(address));
    Fn fn;
    std::memcpy(&fn, &address, sizeof(fn));
    return fn;
}
