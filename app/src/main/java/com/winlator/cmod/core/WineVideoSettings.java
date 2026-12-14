package com.winlator.cmod.core;

public final class WineVideoSettings {
    public static final String DXGI_DEVICE_MANAGER_WORKAROUND = "WINE_DO_NOT_CREATE_DXGI_DEVICE_MANAGER";

    private WineVideoSettings() {}

    public static boolean isDisabled(String name, String value) {
        return DXGI_DEVICE_MANAGER_WORKAROUND.equals(name) && LaunchEnvironment.isVideoOverrideDisabled(value);
    }

    public static void apply(EnvVars environment) {
        String key = DXGI_DEVICE_MANAGER_WORKAROUND;
        if (isDisabled(key, environment.get(key))) environment.remove(key);
    }
}
