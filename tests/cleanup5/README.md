# Cleanup 5.0 — host regression checks for stages 1–4

These checks use disposable directories, no real Steam account, and no APK.

- Run `bash tests/cleanup5/sysvshm-build.sh` to exercise three working directories,
  both per-ABI commands, and all four configuration/build failure points.
  This uses a fake CMake executable and does not check the actual ELF output.
- From `app/native/steam/client/rust`, run `cargo test --locked --lib` with
  a current Rust toolchain. The ownership regression test checks that imported
  files and modified files are not claimed for subsequent deletion.
- With a host C++20 compiler, JNI and libarchive development headers, build the
  save regression test (set `JAVA_HOME` to a JDK):
  ```sh
  c++ -std=c++20 -Iapp/native -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" \
      tests/cleanup5/save-restore.cpp app/native/storage/saves/save_manager.cpp \
      app/native/storage/saves/save_rules.cpp app/native/storage/files/zip.cpp \
      app/native/platform/owned_descriptor.cpp -larchive -lz -o /tmp/winnext-save-test
  /tmp/winnext-save-test
  ```
- The JNI host tests use the real no-replace rename and verified unlink
  implementations with a standalone JVM (Kotlin compiler and JDK required):
  ```sh
  c++ -std=c++20 -shared -fPIC -Iapp/native -I"$JAVA_HOME/include" \
      -I"$JAVA_HOME/include/linux" app/native/storage/files/filesystem.cpp \
      app/native/storage/files/steam_files.cpp app/native/platform/owned_descriptor.cpp \
      -o /tmp/libwinlite_files_test.so
  kotlinc tests/cleanup5/jni/*.kt -include-runtime -d /tmp/winnext-files-test.jar
  java -Djava.library.path=/tmp -jar /tmp/winnext-files-test.jar
  ```

Android device acceptance remains necessary for SAF on supported filesystems,
Steam pause/resume with live depots and DLC, guest ABI builds, and runtime/core
installation and recovery under real storage and process failures. Unverified,
incomplete and modified Steam files are deliberately retained rather than
recursively removing an installation directory. The ImageFS transaction replaces
system entries only; it retains `home`, `opt`, `storage` and other top-level data.

## Stage 8: complete Steam cache

Run the host cache test against the actual native atomic file writer (Kotlin
compiler, JDK, C++20 and an org.json JVM JAR required). Use an unprivileged user
so the read-only-directory fault injection works.

```sh
c++ -std=c++20 -shared -fPIC -Iapp/native -I"$JAVA_HOME/include" \
    -I"$JAVA_HOME/include/linux" app/native/storage/files/filesystem.cpp \
    app/native/platform/owned_descriptor.cpp -o /tmp/libwinlite_files_test.so
kotlinc -cp "$JSON_JAR" tests/cleanup5/steam/*.kt \
    app/kotlin/steam/SteamLibraryCache.kt app/kotlin/steam/SteamLibrarySync.kt \
    -include-runtime -d /tmp/winnext-steam-cache-test.jar
java -Djava.library.path=/tmp -cp "/tmp/winnext-steam-cache-test.jar:$JSON_JAR" steam.SteamCacheTestKt
```

Stages 5–8 also require device checks: offline Proton restore, shared-DLL
journal rollback and clone, settings conflicts and display modes, catalog
ordering with installed/remote versions, lifecycle cancellation and StrictMode,
and CA trust store replacement. No live Steam account is used by this test.
