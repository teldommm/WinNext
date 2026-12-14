package com.winlator.cmod.xenvironment.components;

import android.app.Service;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.util.Log;

import androidx.preference.PreferenceManager;

import com.winlator.cmod.box64.Box64PresetManager;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.ssbs.ForceSsbs;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.contents.ContentProfile;
import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.core.Callback;
import com.winlator.cmod.core.DefaultVersion;
import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.GPUInformation;
import com.winlator.cmod.core.OnExtractFileListener;
import com.winlator.cmod.core.LaunchEnvironment;
import com.winlator.cmod.core.ProcessHelper;
import com.winlator.cmod.core.RuntimeSelection;
import com.winlator.cmod.core.TarCompressorUtils;
import com.winlator.cmod.core.WineInfo;
import com.winlator.cmod.core.WineRegistryEditor;
import com.winlator.cmod.fexcore.FEXCorePresetManager;
import com.winlator.cmod.xconnector.UnixSocketConfig;
import com.winlator.cmod.xenvironment.EnvironmentComponent;
import com.winlator.cmod.xenvironment.ImageFs;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

public class GuestProgramLauncherComponent extends EnvironmentComponent {
    private static int pid = -1;
    private static long launchId;
    private static final Object lock = new Object();
    private final ContentsManager contentsManager;
    private final WineInfo wineInfo;
    private final Container container;
    private final Shortcut shortcut;
    private final EnvVars envVars;
    private final String screen;
    private final boolean systemVulkanFallback;
    private final RuntimeSelection.Translators translators;
    private Callback<Integer> terminationCallback;

    private boolean applyRuntimeContent(
            ContentProfile.ContentType type,
            String version,
            Context context,
            String bundledAsset,
            File destination) {
        ContentProfile profile = RuntimeSelection.installedTranslator(contentsManager, type, version);
        if (profile != null) return contentsManager.applyContent(profile);
        // Bundled FEXCore archives carry the .wcp layout (system32/ + aarch64-unix/): route each part.
        if (type == ContentProfile.ContentType.CONTENT_TYPE_FEXCORE) {
            return TarCompressorUtils.extract(
                    TarCompressorUtils.Type.ZSTD,
                    context,
                    bundledAsset,
                    destination,
                    fexcoreLayout(destination));
        }
        return TarCompressorUtils.extract(
                TarCompressorUtils.Type.ZSTD,
                context,
                bundledAsset,
                destination);
    }

    // ${libdir}/wine/aarch64-unix of the .wcp profiles (ContentsManager: ${libdir} = <ImageFs>/usr/lib).
    private static final String FEXCORE_UNIX_LIB_DIR = "usr/lib/wine/aarch64-unix";
    private static final String FEXCORE_UNIX_LIB_PROBE = "libwow64fex.so";

    private File fexcoreUnixLibDir() {
        return new File(environment.getImageFs().getRootDir(), FEXCORE_UNIX_LIB_DIR);
    }

    /**
     * Bundled FEXCore archives keep the layout of the .wcp packages: {@code system32/*.dll} go to the
     * prefix and {@code aarch64-unix/*.so} to the ImageFs. Files at the archive root (the old flat
     * layout) still go to system32.
     */
    private OnExtractFileListener fexcoreLayout(File system32dir) {
        final Path base = system32dir.toPath().toAbsolutePath().normalize();
        final File unixLibDir = fexcoreUnixLibDir();
        return (file, size) -> {
            String name = base.relativize(file.toPath().toAbsolutePath().normalize()).toString();
            if (name.equals("system32") || name.equals("aarch64-unix")) return null;
            File target = file;
            if (name.startsWith("system32/")) target = new File(system32dir, name.substring("system32/".length()));
            else if (name.startsWith("aarch64-unix/")) target = new File(unixLibDir, name.substring("aarch64-unix/".length()));
            else return file;
            File parent = target.getParentFile();
            if (parent != null && !parent.isDirectory()) parent.mkdirs();
            return target;
        };
    }

    private void extractBox64Files() {
        ImageFs imageFs = environment.getImageFs();
        Context context = environment.getContext();

        String box64Version = translators.getBoxVersion();

        Log.d("GuestProgramLauncherComponent", "box64Version: " + box64Version);

        File rootDir = imageFs.getRootDir();

        if (!box64Version.equals(container.getExtra("box64Version"))) {
            boolean applied = applyRuntimeContent(
                    ContentProfile.ContentType.CONTENT_TYPE_BOX64,
                    box64Version,
                    context,
                    "box64/box64-" + box64Version + ".tzst",
                    rootDir);
            if (applied) {
                container.putExtra("box64Version", box64Version);
                container.saveData();
            } else {
                Log.e("GuestProgramLauncherComponent", "Unable to apply Box64 version " + box64Version);
            }
        }

        File box64File = new File(rootDir, "/usr/bin/box64");
        if (box64File.exists()) {
            FileUtils.chmod(box64File, 0755);
        }
    }

    private void extractEmulatorsDlls() {
        Context context = environment.getContext();
        File rootDir = environment.getImageFs().getRootDir();
        File system32dir = new File(rootDir + "/home/xuser/.wine/drive_c/windows/system32");
        boolean containerDataChanged = false;

        String wowbox64Version = translators.getBoxVersion();
        String fexcoreVersion = translators.getFexVersion();

        Log.d("GuestProgramLauncherComponent", "Runtime packages: WOWBox64 " + wowbox64Version + ", FEXCore " + fexcoreVersion);

        if (!wowbox64Version.equals(container.getExtra("box64Version"))) {
            boolean applied = applyRuntimeContent(
                    ContentProfile.ContentType.CONTENT_TYPE_WOWBOX64,
                    wowbox64Version,
                    context,
                    "wowbox64/wowbox64-" + wowbox64Version + ".tzst",
                    system32dir);
            if (applied) {
                container.putExtra("box64Version", wowbox64Version);
                containerDataChanged = true;
            } else {
                Log.e("GuestProgramLauncherComponent", "Unable to apply WOWBox64 version " + wowbox64Version);
            }
        }

        ContentProfile fexcoreProfile = RuntimeSelection.installedTranslator(
                contentsManager, ContentProfile.ContentType.CONTENT_TYPE_FEXCORE, fexcoreVersion);
        boolean fexcoreFilesMissing = fexcoreProfile != null
                && !contentsManager.isContentApplied(fexcoreProfile);
        // The unix libs live in the ImageFs, which a system-files reinstall wipes; the container
        // keeps only the version it last applied, so remember that it needs them.
        boolean fexcoreUnixLibsMissing = "1".equals(container.getExtra("fexcoreUnixLibs"))
                && !new File(fexcoreUnixLibDir(), FEXCORE_UNIX_LIB_PROBE).isFile();
        if (!fexcoreVersion.equals(container.getExtra("fexcoreVersion")) || fexcoreFilesMissing || fexcoreUnixLibsMissing) {
            if (fexcoreFilesMissing) {
                Log.w("GuestProgramLauncherComponent",
                        "FEXCore files are missing or incomplete; reapplying " + fexcoreVersion);
            }
            boolean applied = applyRuntimeContent(
                    ContentProfile.ContentType.CONTENT_TYPE_FEXCORE,
                    fexcoreVersion,
                    context,
                    "fexcore/fexcore-" + fexcoreVersion + ".tzst",
                    system32dir);
            if (applied) {
                container.putExtra("fexcoreVersion", fexcoreVersion);
                container.putExtra("fexcoreUnixLibs", new File(fexcoreUnixLibDir(), FEXCORE_UNIX_LIB_PROBE).isFile() ? "1" : "0");
                containerDataChanged = true;
            } else {
                Log.e("GuestProgramLauncherComponent", "Unable to apply FEXCore version " + fexcoreVersion);
            }
        }
        if (containerDataChanged) container.saveData();
    }

    private static final String ARM64EC_TRANSLATOR_KEY = "Software\\Microsoft\\Wow64\\amd64";
    private static final String BOX64EC_DLL = "box64ec.dll";
    private static final String FEXCORE_X64_DLL = "libarm64ecfex.dll";

    public static final class TranslatorSetupException extends IOException {
        private TranslatorSetupException(IOException cause) {
            super(cause.getMessage(), cause);
        }
    }

    public void prepareX64Translator() throws TranslatorSetupException {
        if (!wineInfo.isArm64EC()) return;

        String prefixPath = envVars.get("WINEPREFIX");
        File prefix = new File(prefixPath.isEmpty() ? environment.getImageFs().wineprefix : prefixPath);
        try {
            configureX64Translator(prefix, translators.getEmulator64(), translators.getExplicitEmulator64());
        } catch (IOException e) {
            throw new TranslatorSetupException(e);
        }
    }

    private void configureX64Translator(File prefix, String selection, boolean explicitChoice) throws IOException {
        boolean useBox64EC = Container.EMULATOR64_BOX64EC.equals(selection);
        File systemReg = new File(prefix, "system.reg");
        if (!systemReg.isFile()) {
            if (useBox64EC) throw new IOException("Box64EC requires an initialized Wine prefix: " + prefix);
            return;
        }

        if (useBox64EC) {
            installBox64EC(environment.getContext(), new File(prefix, "drive_c/windows/system32/" + BOX64EC_DLL));
        }

        String wanted = useBox64EC ? BOX64EC_DLL : FEXCORE_X64_DLL;
        String current;
        // Wine uses this entry for x86-64. HODLL is selected separately for 32-bit guests.
        try (WineRegistryEditor registry = new WineRegistryEditor(systemReg)) {
            current = registry.getStringValue(ARM64EC_TRANSLATOR_KEY, null, "");
            if (!wanted.equalsIgnoreCase(current) &&
                    (useBox64EC || explicitChoice || current.isEmpty() || BOX64EC_DLL.equalsIgnoreCase(current))) {
                registry.setStringValue(ARM64EC_TRANSLATOR_KEY, null, wanted);
            } else {
                wanted = current;
            }
        }
        if (!wanted.equalsIgnoreCase(current)) {
            try (WineRegistryEditor registry = new WineRegistryEditor(systemReg)) {
                if (!wanted.equalsIgnoreCase(registry.getStringValue(ARM64EC_TRANSLATOR_KEY, null))) {
                    throw new IOException("Wine registry did not retain the 64-bit translator " + wanted + ": " + systemReg);
                }
            }
        }
        Log.i("GuestProgramLauncherComponent", "Configured x86-64 translator: " + wanted);
    }

    private void installBox64EC(Context context, File dll) throws IOException {
        File system32dir = dll.getParentFile();
        File staged = File.createTempFile("box64ec-", ".tmp", system32dir);
        try {
            String asset = "wowbox64/box64ec-" + DefaultVersion.BOX64EC + ".tzst";
            if (!TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context, asset, system32dir,
                    (file, size) -> BOX64EC_DLL.equals(file.getName()) ? staged : null) || staged.length() == 0) {
                throw new IOException("Could not extract bundled translator " + asset);
            }
            Files.move(staged.toPath(), dll.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            staged.delete();
        }
    }

    public GuestProgramLauncherComponent(ContentsManager contentsManager, WineInfo wineInfo,
            Container container, Shortcut shortcut, EnvVars envVars, String screen, boolean systemVulkanFallback) {
        this.contentsManager = contentsManager;
        this.wineInfo = wineInfo;
        this.container = container;
        this.shortcut = shortcut;
        this.envVars = envVars;
        this.screen = screen;
        this.systemVulkanFallback = systemVulkanFallback;
        this.translators = RuntimeSelection.translators(wineInfo.isArm64EC(), container, shortcut);
    }

    @Override
    public void start() {
        synchronized (lock) {
            if (wineInfo.isArm64EC())
                extractEmulatorsDlls();
            else
                extractBox64Files();
            pid = execGuestProgram(++launchId);
        }
    }

    @Override
    public void stop() {
        synchronized (lock) {
            if (pid != -1) {
                ProcessHelper.killLauncher(pid);
                pid = -1;
            }
        }
    }

    private static void addFirstExistingPreload(List<String> preloads, File... candidates) {
        for (File candidate : candidates) {
            if (candidate.exists()) {
                preloads.add(candidate.getAbsolutePath());
                return;
            }
        }
    }

    private static String primaryDns(Context context) {
        ConnectivityManager manager = (ConnectivityManager) context.getSystemService(Service.CONNECTIVITY_SERVICE);
        Network network = manager == null ? null : manager.getActiveNetwork();
        LinkProperties properties = network == null ? null : manager.getLinkProperties(network);
        if (properties == null) return null;
        List<InetAddress> servers = properties.getDnsServers();
        return servers.isEmpty() ? null : servers.get(0).getHostAddress();
    }

    private static File installFakeInput(File nativeLibDir, File guestLibDir) {
        File source = new File(nativeLibDir, "libfakeinput.so");
        File destination = new File(guestLibDir, "libfakeinput.so");
        try {
            if (source.exists()) {
                FileUtils.copy(source, destination);
            } else {
                Log.e("GuestLauncher", "libfakeinput.so not found: " + source.getAbsolutePath());
            }
        } catch (Exception error) {
            Log.e("GuestLauncher", "Could not install libfakeinput.so", error);
        }
        return destination;
    }

    private String installSsbsPreload(ImageFs imageFs, File nativeLibDir) {
        // Probe the active Wine layer. Different packages can share the same Proton version.
        File ntdll = new File(imageFs.getWinePath(), "lib/wine/aarch64-unix/ntdll.so");
        if (FileUtils.fileContainsAny(ntdll, "WINE_FORCE_SSBS")) return null;

        File source = new File(nativeLibDir, "libssbs.so");
        File destination = new File(imageFs.getLibDir(), "libssbs.so");
        if (source.isFile() && !FileUtils.copy(source, destination)) {
            Log.w("GuestLauncher", "Could not install libssbs.so");
        }
        return destination.isFile() && destination.length() > 0 ? destination.getAbsolutePath() : null;
    }

    public void setTerminationCallback(Callback<Integer> terminationCallback) {
        this.terminationCallback = terminationCallback;
    }

    private int execGuestProgram(long id) {
        Context context = environment.getContext();
        ImageFs imageFs = environment.getImageFs();
        File rootDir = imageFs.getRootDir();

        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
        File nativeLibDir = new File(context.getApplicationInfo().nativeLibraryDir);
        File guestLibDir = imageFs.getLibDir();
        List<String> preloads = new ArrayList<>();
        File sysvshm = new File(guestLibDir, "libandroid-sysvshm.so");
        if (sysvshm.exists()) preloads.add(sysvshm.getPath());
        File fakeInput = installFakeInput(nativeLibDir, guestLibDir);
        if (fakeInput.exists()) preloads.add(fakeInput.getAbsolutePath());
        addFirstExistingPreload(preloads,
                new File("/system/lib64/libjpeg.so"), new File("/system_ext/lib64/libjpeg.so"));
        addFirstExistingPreload(preloads,
                new File("/system/lib64/libcrypto.so"), new File("/system_ext/lib64/libcrypto.so"),
                new File(guestLibDir, "libcrypto.so.3"));

        File devInputDir = new File(rootDir, "dev/input");
        devInputDir.mkdirs();

        boolean arm64 = wineInfo.isArm64EC();
        String ssbs = LaunchEnvironment.ssbs(arm64 && ForceSsbs.isSupportedWine(wineInfo.identifier()),
                container.isForceSsbs(), shortcut == null ? "" : shortcut.getExtra("forceSsbs"));
        String ssbsPreload = "1".equals(ssbs) ? installSsbsPreload(imageFs, nativeLibDir) : null;

        LaunchEnvironment.GuestPaths paths = new LaunchEnvironment.GuestPaths(rootDir.getPath(), imageFs.home_path, ImageFs.USER,
                imageFs.getWinePath() + "/bin", imageFs.getBinDir() + "/box64",
                rootDir.getPath() + UnixSocketConfig.SYSVSHM_SERVER_PATH,
                devInputDir.getAbsolutePath(), preloads.toArray(new String[0]));
        LaunchEnvironment.PreparedGuest guest = LaunchEnvironment.guest(envVars,
                Box64PresetManager.getEnvVars("box64", context, translators.getBoxPreset()),
                FEXCorePresetManager.getEnvVars(context, translators.getFexPreset()),
                paths, arm64, translators.getEmulator32(), screen, shortcut,
                GPUInformation.getRenderer(null, null), primaryDns(context),
                preferences.getBoolean("enable_box64_logs", false), ProcessHelper.PRINT_DEBUG,
                preferences.getBoolean("open_with_android_browser", false),
                preferences.getBoolean("share_android_clipboard", false), systemVulkanFallback,
                ssbs, ssbsPreload, () -> {
                    File cacheDir = shortcut != null ? shortcut.getPipelineCacheDir()
                            : container.getDesktopPipelineCacheDir();
                    return cacheDir == null ? null : cacheDir.getPath();
                });

        File box64File = new File(rootDir, "/usr/bin/box64");
        if (box64File.exists()) {
            FileUtils.chmod(box64File, 0755);
        }

        return ProcessHelper.execGuest(guest.getCommand(), guest.getEnvironment(), rootDir, (status) -> {
            synchronized (lock) {
                if (id != launchId) return;
                pid = -1;
            }

            if (terminationCallback != null)
                terminationCallback.call(status);
        });
    }
}
