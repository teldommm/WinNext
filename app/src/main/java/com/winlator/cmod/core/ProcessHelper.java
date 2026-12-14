package com.winlator.cmod.core;

import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.CopyOnWriteArrayList;

public abstract class ProcessHelper {
    public static final boolean PRINT_DEBUG = true; // FIXME change to false
    private static final CopyOnWriteArrayList<Callback<String>> debugCallbacks = new CopyOnWriteArrayList<>();
    public static void killLauncher(int pid) {
        if (pid > 1) GuestProcesses.killLauncher(pid);
    }

    public static boolean hasRunningWineProcesses() {
        return GuestProcesses.running();
    }

    public static int exec(String command) {
        return exec(command, null);
    }

    public static int exec(String command, String[] envp) {
        return exec(command, envp, null);
    }

    public static int exec(String command, String[] envp, File workingDir) {
        return exec(command, envp, workingDir, null);
    }

    public static int exec(String command, String[] envp, File workingDir, Callback<Integer> terminationCallback) {
        return launch(command, envp, workingDir, terminationCallback, false);
    }

    public static int execGuest(String command, String[] envp, File workingDir, Callback<Integer> callback) {
        return launch(command, envp, workingDir, callback, true);
    }

    private static int launch(String command, String[] envp, File workingDir,
                              Callback<Integer> terminationCallback, boolean guest) {
        return ProcessSupervisor.launch(LaunchEnvironment.splitCommand(command), envp, workingDir, terminationCallback,
                guest, !debugCallbacks.isEmpty());
    }

    public static boolean daemon(int pid, File executable, boolean stop) {
        return GuestProcesses.daemon(pid, NativeFiles.path(executable), stop);
    }

    public static int runTimed(String[] command, String[] envp, File dir, int timeoutMs) throws IOException {
        return ProcessSupervisor.run(command, envp, dir, timeoutMs);
    }

    static void debugLine(String line) {
        if (PRINT_DEBUG) System.out.println(line);
        for (Callback<String> callback : debugCallbacks) {
            try { callback.call(line); }
            catch (RuntimeException error) { Log.e("ProcessHelper", "Log listener failed", error); }
        }
    }

    public static void removeAllDebugCallbacks() { debugCallbacks.clear(); }
    public static void addDebugCallback(Callback<String> callback) { debugCallbacks.addIfAbsent(callback); }
    public static void removeDebugCallback(Callback<String> callback) { debugCallbacks.remove(callback); }
}
