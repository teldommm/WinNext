package com.winlator.cmod.core;

import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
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
        return ProcessSupervisor.launch(splitCommand(command), envp, workingDir, terminationCallback,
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

    public static String[] splitCommand(String command) {
        ArrayList<String> result = new ArrayList<>();
        boolean startedQuotes = false;
        StringBuilder value = new StringBuilder();
        char currChar, nextChar;
        for (int i = 0, count = command.length(); i < count; i++) {
            currChar = command.charAt(i);

            if (startedQuotes) {
                if (currChar == '"') {
                    startedQuotes = false;
                    if (value.length() != 0) {
                        value.append('"');
                        result.add(value.toString());
                        value.setLength(0);
                    }
                }
                else value.append(currChar);
            }
            else if (currChar == '"') {
                startedQuotes = true;
                value.append('"');
            }
            else {
                nextChar = i < count-1 ? command.charAt(i+1) : '\0';
                if (currChar == ' ' || (currChar == '\\' && nextChar == ' ')) {
                    if (currChar == '\\') {
                        value.append(' ');
                        i++;
                    }
                    else if (value.length() != 0) {
                        result.add(value.toString());
                        value.setLength(0);
                    }
                }
                else {
                    value.append(currChar);
                    if (i == count-1) {
                        result.add(value.toString());
                        value.setLength(0);
                    }
                }
            }
        }

        return result.toArray(new String[0]);
    }

    public static int getAffinityMask(String cpuList) {
        if (cpuList == null || cpuList.isEmpty()) return 0;
        String[] values = cpuList.split(",");
        int affinityMask = 0;
        for (String value : values) {
            byte index = Byte.parseByte(value);
            affinityMask |= (int)Math.pow(2, index);
        }
        return affinityMask;
    }

    public static int getAffinityMask(boolean[] cpuList) {
        int affinityMask = 0;
        for (int i = 0; i < cpuList.length; i++) {
            if (cpuList[i]) affinityMask |= (int)Math.pow(2, i);
        }
        return affinityMask;
    }

    public static int getAffinityMask(int from, int to) {
        int affinityMask = 0;
        for (int i = from; i < to; i++) affinityMask |= (int)Math.pow(2, i);
        return affinityMask;
    }

    public static ArrayList<String> listRunningWineProcesses() {
        ArrayList<String> result = new ArrayList<>();
        for (int id : GuestProcesses.pids()) result.add(Integer.toString(id));
        return result;
    }
}
