# WinNext Vulkan Perf

Apply the ZIP at the root of WinNext main, revision e52f261c7e952de61b3b6abeca9e0c7a24b34288. Allow replacement of the five native source files, then rebuild the app. No APK is included.

## What changed

Vulkan Perf reports the sum of elapsed CPU preparation, command recording and submission intervals for a render cycle. It includes time lost to scheduling during those intervals. Explicit fence waits, swapchain acquisition and presentation are outside the measured intervals. The extra command recording and submission steps for LSFG contribute to the same report. Internal stalls in driver calls such as queue submission may still contribute.

The target uses the display rate and the lower positive cap known to WinNext and DXVK. A DXVK cap change refreshes the target on the next draw. The producer limiter and Vulkan Pacer retain their original behavior. The target describes a source cycle, so an LSFG multiplier does not multiply the cap.

## Host regression checks

Run from the root of WinNext on Linux with Bash, g++ with C++20 and UBSan, sed and grep.

```bash
bash app/src/test/native/vulkan_perf/run.sh
bash app/src/test/native/thread_hints/run.sh
```

The first suite compiles the renderer hint and dynamic ADPF loader against a recording Android API. It isolates the X11 and renderer rate methods from Android dependencies. Timing checks cover four active segments separated by simulated waits and CPU contention on one logical CPU. The contention check skips if CPU affinity is unavailable. The second suite tests independent guest Thread Hints.

## Device verification

On an Android device with native performance hint support, check the WinLite_Renderer log for a PerfHint session. Compare Perfetto traces with Vulkan Perf on and off. Test 30 and 60 FPS caps, Vulkan Pacer on and off, LSFG, cursor resizing, refresh changes, backgrounding and resuming. Host checks cannot establish FPS or power improvements on a device.
