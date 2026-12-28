# WinNext guest Thread Hints

This source overlay targets [WinNext 89533c0](https://github.com/teldommm/WinNext/tree/89533c0d6bf9758ca05a5d028b29c5e846effe6d). Extract the archive in the project root and allow replacement of the included files. Rebuild the app to use the changes.

## Timing

The guest workload is one source frame cycle. NativeScreen timestamps consecutive accepted frames from the selected X11 window with the same monotonic clock. The elapsed period includes pacing and any waits inside the game. It does not isolate CPU, GPU or individual thread execution. The renderer retains its own independent session.

The worker still scans guest threads every 900 ms, or every second during trials. An active session receives fresh cycles through a single pending slot. If the worker falls behind, only the newest complete cycle is kept. The producer can drop a sample on contention. ADPF and procfs operations run outside the X11 lock on the worker.

Each measured cycle is submitted at most once. Opening or reconfiguring a session discards intervals that began before the change. The worker skips reports older than 250 ms and cycles longer than the greater of 250 ms and two target periods. These guards suppress pause gaps but can also discard long stalls. An empty scan closes the session. A missing frame never triggers a periodic report.

The target is one frame period at the lower of the display rate and active positive caps. The DXVK cap affects hint telemetry even when Vulkan Pacer is disabled. Neither limiter is changed.

[Android NDK Performance Hint Manager](https://developer.android.com/ndk/reference/group/a-performance-hint#aperformancehint_reportactualworkduration) describes the work duration contract.

## Host regression checks

Run from the root of WinNext on Linux with Bash, g++ (C++20), GNU ld and sed.

```bash
bash app/src/test/native/thread_hints/run.sh
SANITIZE=1 bash app/src/test/native/cpu/run.sh kernel
```

The first command runs with UBSan, a recording ADPF table, a synthetic procfs and a stub X11 frame source. It exercises the real worker and isolates the inline X11 limit method. The second runs the existing placement suite. The optional kernel cases require CPUs 0 through 7.

## Device checks

Test Android 12 and Android 13 or later with Thread Hints enabled. Confirm creation for the guest TIDs and inspect actual reports during play. Compare 30 and 60 FPS caps in both orders with Vulkan Pacer on and off. Check a static scene, app backgrounding, resuming, battery saver, a window change, and HUD toggles. Compare frame times and thermal behavior under equivalent load.
