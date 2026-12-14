package com.winlator.cmod.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import com.winlator.cmod.R
import com.winlator.cmod.xenvironment.ImageFs
import com.winlator.cmod.xserver.ScreenInfo
import java.io.File
import java.util.regex.Pattern

object WineThemeManager {
    enum class Theme { LIGHT, DARK }
    enum class BackgroundType { IMAGE, COLOR }

    const val DEFAULT_DESKTOP_THEME = "DARK,IMAGE,#0277bd"
    private const val DESKTOP = "Control Panel\\Desktop"
    private const val COLORS = "Control Panel\\Colors"
    private const val THEME_MANAGER = "Software\\Microsoft\\Windows\\CurrentVersion\\ThemeManager"
    private const val WALLPAPER_PATH = "${ImageFs.CACHE_PATH}/wallpaper.bmp"
    private val themeSeparator = Pattern.compile(",")

    class ThemeInfo(value: String) {
        @JvmField val theme: Theme
        @JvmField val backgroundType: BackgroundType
        @JvmField val backgroundColor: Int

        init {
            val values = themeSeparator.split(value)
            theme = Theme.valueOf(values[0])
            if (values.size < 3) {
                backgroundType = BackgroundType.IMAGE
                backgroundColor = Color.parseColor(values[1])
            } else {
                backgroundType = BackgroundType.valueOf(values[1])
                backgroundColor = Color.parseColor(values[2])
            }
        }
    }

    @JvmStatic
    fun apply(context: Context, themeInfo: ThemeInfo, screenInfo: ScreenInfo) {
        val imageFs = ImageFs.find(context)
        val userRegFile = File(imageFs.rootDir, "${ImageFs.WINEPREFIX}/user.reg")
        val color = themeInfo.backgroundColor
        val background = "${Color.red(color)} ${Color.green(color)} ${Color.blue(color)}"
        val useWallpaper = themeInfo.backgroundType == BackgroundType.IMAGE
        if (useWallpaper) createWallpaperBitmap(context, imageFs, screenInfo)

        WineRegistryEditor(userRegFile).use { registry ->
            if (useWallpaper) registry.setStringValue(DESKTOP, "Wallpaper", WALLPAPER_PATH)
            else registry.removeValue(DESKTOP, "Wallpaper")
            registry.removeValue(THEME_MANAGER, "DllName")
            registry.setStringValue(THEME_MANAGER, "ThemeActive", "0")

            val palette = if (themeInfo.theme == Theme.LIGHT) lightColors else darkColors
            for ((key, value) in palette) registry.setStringValue(COLORS, key, value ?: background)
        }
    }

    private fun createWallpaperBitmap(context: Context, imageFs: ImageFs, screenInfo: ScreenInfo) {
        val width = screenInfo.width.toInt()
        val height = screenInfo.height.toInt()
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val userWallpaper = getUserWallpaperFile(context)
            val custom = if (userWallpaper.isFile) {
                BitmapFactory.decodeFile(userWallpaper.path).also { bitmap ->
                    if (bitmap == null) FileUtils.delete(userWallpaper)
                }
            } else null
            val wallpaper = custom ?: BitmapFactory.decodeResource(context.resources, R.drawable.wallpaper)
            try {
                if (wallpaper != null) {
                    val source = Rect(0, 0, wallpaper.width, wallpaper.height)
                    val target = Rect(0, 0, width, height)
                    Canvas(output).drawBitmap(wallpaper, source, target, Paint(Paint.ANTI_ALIAS_FLAG))
                }
                MSBitmap.create(output, File(imageFs.rootDir, WALLPAPER_PATH))
            } finally {
                if (wallpaper != null && !wallpaper.isRecycled) wallpaper.recycle()
            }
        } finally {
            if (!output.isRecycled) output.recycle()
        }
    }

    @JvmStatic
    fun getUserWallpaperFile(context: Context): File = synchronized(this) {
        val wallpaperDir = File(context.filesDir, "wallpaper")
        if (!wallpaperDir.isDirectory) wallpaperDir.mkdirs()
        val target = File(wallpaperDir, "user-wallpaper.png")
        migrateLegacyWallpaper(context, target)
        target
    }

    private fun migrateLegacyWallpaper(context: Context, target: File) {
        val rootDir = ImageFs.find(context).rootDir
        val xuserAlias = File(rootDir, "home/${ImageFs.USER}")
        val legacy = File(xuserAlias, ".config/user-wallpaper.png")
        val aliasIsSymlink = FileUtils.isSymlink(xuserAlias)

        if (!target.isFile && legacy.isFile) {
            target.parentFile?.let { if (!it.isDirectory) it.mkdirs() }
            FileUtils.copy(legacy, target)
            val migrated = BitmapFactory.decodeFile(target.path)
            if (migrated == null) FileUtils.delete(target)
            else migrated.recycle()
        }

        if (!aliasIsSymlink && legacy.isFile) {
            FileUtils.delete(legacy)
            val configDir = legacy.parentFile
            if (configDir != null && configDir.isDirectory && FileUtils.isEmpty(configDir)) configDir.delete()
            if (xuserAlias.isDirectory && FileUtils.isEmpty(xuserAlias)) xuserAlias.delete()
        }
    }

    private val lightColors: Map<String, String?> = mapOf(
        "ActiveBorder" to "245 245 245",
        "ActiveTitle" to "96 125 139",
        "Background" to null,
        "ButtonAlternateFace" to "245 245 245",
        "ButtonDkShadow" to "158 158 158",
        "ButtonFace" to "245 245 245",
        "ButtonHilight" to "224 224 224",
        "ButtonLight" to "255 255 255",
        "ButtonShadow" to "158 158 158",
        "ButtonText" to "0 0 0",
        "GradientActiveTitle" to "96 125 139",
        "GradientInactiveTitle" to "117 117 117",
        "GrayText" to "158 158 158",
        "Hilight" to "2 136 209",
        "HilightText" to "255 255 255",
        "HotTrackingColor" to "2 136 209",
        "InactiveBorder" to "255 255 255",
        "InactiveTitle" to "117 117 117",
        "InactiveTitleText" to "200 200 200",
        "InfoText" to "0 0 0",
        "InfoWindow" to "255 255 255",
        "Menu" to "245 245 245",
        "MenuBar" to "245 245 245",
        "MenuHilight" to "2 136 209",
        "MenuText" to "0 0 0",
        "Scrollbar" to "245 245 245",
        "TitleText" to "255 255 255",
        "Window" to "245 245 245",
        "WindowFrame" to "158 158 158",
        "WindowText" to "0 0 0",
    )

    private val darkColors: Map<String, String?> = mapOf(
        "ActiveBorder" to "48 48 48",
        "ActiveTitle" to "33 33 33",
        "Background" to null,
        "ButtonAlternateFace" to "33 33 33",
        "ButtonDkShadow" to "0 0 0",
        "ButtonFace" to "33 33 33",
        "ButtonHilight" to "48 48 48",
        "ButtonLight" to "48 48 48",
        "ButtonShadow" to "0 0 0",
        "ButtonText" to "255 255 255",
        "GradientActiveTitle" to "33 33 33",
        "GradientInactiveTitle" to "33 33 33",
        "GrayText" to "117 117 117",
        "Hilight" to "2 136 209",
        "HilightText" to "255 255 255",
        "HotTrackingColor" to "2 136 209",
        "InactiveBorder" to "48 48 48",
        "InactiveTitle" to "33 33 33",
        "InactiveTitleText" to "117 117 117",
        "InfoText" to "255 255 255",
        "InfoWindow" to "255 255 255",
        "Menu" to "33 33 33",
        "MenuBar" to "48 48 48",
        "MenuHilight" to "2 136 209",
        "MenuText" to "255 255 255",
        "Scrollbar" to "48 48 48",
        "TitleText" to "255 255 255",
        "Window" to "48 48 48",
        "WindowFrame" to "0 0 0",
        "WindowText" to "255 255 255",
    )
}
