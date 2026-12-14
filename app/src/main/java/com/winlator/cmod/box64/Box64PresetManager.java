package com.winlator.cmod.box64;

import android.content.Context;

import com.winlator.cmod.R;
import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.core.LaunchEnvironment;
import com.winlator.cmod.core.TranslatorPresetStore;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Locale;

public abstract class Box64PresetManager {
    public static EnvVars getEnvVars(String prefix, Context context, String id) {
        if (!id.startsWith(Box64Preset.CUSTOM)) return LaunchEnvironment.box64Preset(prefix.toUpperCase(Locale.ENGLISH), id);

        EnvVars environment = new EnvVars();
        for (String[] preset : new TranslatorPresetStore(context, prefix).entries()) {
            if (preset[0].equals(id)) {
                environment.putAll(preset[2]);
                break;
            }
        }
        return environment;
    }

    public static ArrayList<Box64Preset> getPresets(String prefix, Context context) {
        ArrayList<Box64Preset> presets = new ArrayList<>();
        presets.add(new Box64Preset(Box64Preset.STABILITY, context.getString(R.string.stability)));
        presets.add(new Box64Preset(Box64Preset.COMPATIBILITY, context.getString(R.string.compatibility)));
        presets.add(new Box64Preset(Box64Preset.INTERMEDIATE, context.getString(R.string.intermediate)));
        presets.add(new Box64Preset(Box64Preset.PERFORMANCE, context.getString(R.string.performance)));
        presets.add(new Box64Preset(Box64Preset.UNITY, context.getString(R.string.unity)));
        presets.add(new Box64Preset(Box64Preset.UNITY_MONO_BLEEDING_EDGE, context.getString(R.string.unity_mono_bleeding_edge)));
        presets.add(new Box64Preset(Box64Preset.DENUVO, context.getString(R.string.denuvo)));
        for (String[] preset : new TranslatorPresetStore(context, prefix).entries()) presets.add(new Box64Preset(preset[0], preset[1]));
        return presets;
    }

    public static Box64Preset getPreset(String prefix, Context context, String id) {
        for (Box64Preset preset : getPresets(prefix, context)) if (preset.id.equals(id)) return preset;
        return null;
    }

    public static int getNextPresetId(Context context, String prefix) {
        return new TranslatorPresetStore(context, prefix).nextId();
    }

    public static void editPreset(String prefix, Context context, String id, String name, EnvVars envVars) {
        new TranslatorPresetStore(context, prefix).edit(id, name, envVars);
    }

    public static void duplicatePreset(String prefix, Context context, String id) {
        ArrayList<Box64Preset> presets = getPresets(prefix, context);
        Box64Preset originPreset = null;
        for (Box64Preset preset : presets) {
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
            for (Box64Preset preset : presets) {
                if (preset.name.equals(newName)) {
                    found = true;
                    break;
                }
            }
            if (!found) break;
        }

        editPreset(prefix, context, null, newName, getEnvVars(prefix, context, originPreset.id));
    }

    public static void removePreset(String prefix, Context context, String id) {
        new TranslatorPresetStore(context, prefix).remove(id);
    }

    public static void exportPreset(String prefix, Context context, String id) {
        new TranslatorPresetStore(context, prefix).exportPreset(id);
    }

    public static boolean importPreset(String prefix, Context context, InputStream stream) {
        return new TranslatorPresetStore(context, prefix).importPreset(stream);
    }
}
