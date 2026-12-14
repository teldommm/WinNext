package com.winlator.cmod.fexcore;

import android.content.Context;

import com.winlator.cmod.R;
import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.core.LaunchEnvironment;
import com.winlator.cmod.core.TranslatorPresetStore;

import java.io.InputStream;
import java.util.ArrayList;

public class FEXCorePresetManager {
    public static EnvVars getEnvVars(Context context, String id) {
        if (!id.startsWith(FEXCorePreset.CUSTOM)) return LaunchEnvironment.fexPreset(id);

        EnvVars environment = new EnvVars();
        for (String[] preset : new TranslatorPresetStore(context, "fexcore").entries()) {
            if (preset[0].equals(id)) {
                environment.putAll(preset[2]);
                break;
            }
        }
        return environment;
    }

    public static ArrayList<FEXCorePreset> getPresets(Context context) {
        ArrayList<FEXCorePreset> presets = new ArrayList<>();
        presets.add(new FEXCorePreset(FEXCorePreset.STABILITY, context.getString(R.string.stability)));
        presets.add(new FEXCorePreset(FEXCorePreset.COMPATIBILITY, context.getString(R.string.compatibility)));
        presets.add(new FEXCorePreset(FEXCorePreset.INTERMEDIATE, context.getString(R.string.intermediate)));
        presets.add(new FEXCorePreset(FEXCorePreset.PERFORMANCE, context.getString(R.string.performance)));
        presets.add(new FEXCorePreset(FEXCorePreset.PERFORMANCE_TSO, context.getString(R.string.performance_tso)));
        presets.add(new FEXCorePreset(FEXCorePreset.EXTREME, context.getString(R.string.extreme)));
        presets.add(new FEXCorePreset(FEXCorePreset.DENUVO, context.getString(R.string.denuvo)));
        for (String[] preset : new TranslatorPresetStore(context, "fexcore").entries()) presets.add(new FEXCorePreset(preset[0], preset[1]));
        return presets;
    }

    public static FEXCorePreset getPreset(Context context, String id) {
        for (FEXCorePreset preset : getPresets(context)) if (preset.id.equals(id)) return preset;
        return null;
    }

    public static int getNextPresetId(Context context) {
        return new TranslatorPresetStore(context, "fexcore").nextId();
    }

    public static void editPreset(Context context, String id, String name, EnvVars envVars) {
        new TranslatorPresetStore(context, "fexcore").edit(id, name, envVars);
    }

    public static void duplicatePreset(Context context, String id) {
        ArrayList<FEXCorePreset> presets = getPresets(context);
        FEXCorePreset originPreset = null;
        for (FEXCorePreset preset : presets) {
            if (preset.id.equals(id)) {
                originPreset = preset;
                break;
            }
        }
        if (originPreset == null) return;

        String newName;
        for (int i = 1;;i++) {
            newName = originPreset.name+" ("+i+")";
            boolean found = false;
            for (FEXCorePreset preset : presets) {
                if (preset.name.equals(newName)) {
                    found = true;
                    break;
                }
            }
            if (!found) break;
        }

        editPreset(context, null, newName, getEnvVars(context, originPreset.id));
    }

    public static void removePreset(Context context, String id) {
        new TranslatorPresetStore(context, "fexcore").remove(id);
    }

    public static void exportPreset(Context context, String id) {
        new TranslatorPresetStore(context, "fexcore").exportPreset(id);
    }

    public static boolean importPreset(Context context, InputStream stream) {
        return new TranslatorPresetStore(context, "fexcore").importPreset(stream);
    }
}
