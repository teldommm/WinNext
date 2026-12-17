#pragma once

#include <jni.h>
#include <exception>

#include <string_view>

namespace winlite::jni {

// Thrown after a pending Java exception or when a required string is null.
// Bridges catch it without clearing the pending exception.
struct ReadError final : std::exception {};

// RAII access to a Java string's modified UTF-8 bytes. Strings read from
// java.lang.String via NewStringUTF follow the same modified UTF-8 convention.
class StringChars {
    JNIEnv* environment;
    jstring value;
    const char* chars = nullptr;

public:
    StringChars(JNIEnv* environment, jstring value, bool required = true)
        : environment(environment), value(value) {
        if (!value) {
            if (required) {
                if (auto type = environment->FindClass("java/lang/NullPointerException")) {
                    environment->ThrowNew(type, "Missing JNI string");
                }
                throw ReadError{};
            }
            return;
        }
        chars = environment->GetStringUTFChars(value, nullptr);
        if (!chars) throw ReadError{};
    }

    StringChars(const StringChars&) = delete;
    StringChars& operator=(const StringChars&) = delete;

    ~StringChars() {
        if (chars) environment->ReleaseStringUTFChars(value, chars);
    }

    std::string_view view() const { return chars ? std::string_view(chars) : std::string_view{}; }
    explicit operator bool() const { return chars != nullptr; }
};

} // namespace winlite::jni
