#pragma once

#include "platform/adpf_api.h"
#include <jni.h>

namespace guest {
platform::AdpfApi android12Hints();
bool bindAndroid12Hints(JNIEnv* env, jobject manager);
}
