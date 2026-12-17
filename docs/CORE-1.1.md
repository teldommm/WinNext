# Core 1.1 verification after 76fa2ef

## Contracts

Gradle generates the launch, rollback, shutdown, session command and component identifiers from the engine headers. The Android adapter validates the native plans before opening a session. Each required operation must occur once. DirectAudio is optional. Android owns microphone permission checks and display handles.

DirectXInput uses C++ by design. The Android writer publishes gamepad slots and handles vibration. The guest DLLs report Xbox 360 controller identifiers (045e, 028e). The current writer does not request per-slot identity overrides, hidden slots or forwarding through the old Rust control block. The Steam client still uses Rust.

The Wine prefix must resolve below the selected container home inside ImageFS. The launcher resolves the active home alias before extraction. The archive engine rejects intermediate symbolic links. A failed installation leaves the pending marker for the next launch.

A container removal checks the confirmed shortcut names again under the edit lease. A conflicting name, unreadable desktop or failed copy stops relocation before source deletion. A preparation failure rolls back newly created desktop files. Once recursive deletion starts, a filesystem error can leave a partial source. The prepared copies are retained in that case.

## Reproduction on Linux

Use the project Android build dependencies, a JDK, a C++20 compiler, libarchive 13 and zlib development files. Run these commands from the repository root.

    bash tools/test-native.sh
    ./gradlew :app:assembleDebug
    bash tools/test-bridge.sh debug

CI runs the bridge checks against the release classes. The Kotlin harness reuses the compiler cached by Gradle. It loads host builds of the native engines and the actual Android Kotlin declarations.

The native suite covers Wine preparation, registry operations, graphics fallback, container leases, interrupted alias replacement, legacy home preservation, gamepad input and publication of concurrent snapshots. The bridge suite covers bundled FEXCore archives, blocked links, shortcut conflicts and rollback, Unicode profile backups, restoration, renaming and session plans.

## Device verification

- Start and restart an ARM64EC container with each bundled FEXCore version. Switch versions and interrupt an installation before retrying.
- Try moving games into a container with a conflicting name. Check Steam bindings and pinned icons after a successful move.
- Try removing an in-use component and a component whose files cannot be deleted. Neither case should show success.
- Back up and restore an Android profile with a supplementary character in its name.
- Exercise Wine, Steam and cloud saves, graphics fallback, audio permission denial, touch input, controller hot plugging and vibration.
