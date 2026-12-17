package com.winlator.cmod.core

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Rect
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.PreferenceManager
import com.winlator.cmod.steam.SteamService
import kotlin.system.exitProcess

@Suppress("DEPRECATION")
object AppUtils {
    @JvmStatic
    fun keepScreenOn(activity: Activity) {
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    @JvmStatic
    fun applyOrientationMode(activity: Activity) {
        val preferences = PreferenceManager.getDefaultSharedPreferences(activity)
        val automaticOrientation = if (preferences.getBoolean("orientation_locked", false)) {
            ActivityInfo.SCREEN_ORIENTATION_LOCKED
        } else {
            ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
        activity.requestedOrientation = when (preferences.getString("orientation_mode", "auto")) {
            "vertical" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            "horizontal" -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else -> automaticOrientation
        }
    }

    @JvmStatic
    fun restartApplication(context: Context) {
        restartApplication(context, 0)
    }

    @JvmStatic
    fun restartApplication(context: Context, target: Intent) {
        SteamService.shutdown(context)
        target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(target)
        exitProcess(0)
    }

    @JvmStatic
    fun restartApplication(context: Context, selectedMenuItemId: Int) {
        SteamService.shutdown(context)
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val mainIntent = Intent.makeRestartActivityTask(checkNotNull(launchIntent).component)
        if (selectedMenuItemId > 0) mainIntent.putExtra("selected_menu_item_id", selectedMenuItemId)
        context.startActivity(mainIntent)
        exitProcess(0)
    }

    @JvmStatic
    fun showKeyboard(activity: AppCompatActivity) {
        val inputMethod = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.Q) {
            activity.window.decorView.postDelayed({
                inputMethod.toggleSoftInput(InputMethodManager.SHOW_FORCED, 0)
            }, 500L)
        } else {
            inputMethod.toggleSoftInput(InputMethodManager.SHOW_FORCED, 0)
        }
    }

    @JvmStatic
    fun hideSystemUI(activity: Activity) {
        val window = activity.window
        val decorView = window.decorView
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            decorView.windowInsetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            val flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY

            decorView.systemUiVisibility = flags
            decorView.setOnSystemUiVisibilityChangeListener { visibility ->
                if (visibility and View.SYSTEM_UI_FLAG_FULLSCREEN == 0) {
                    decorView.systemUiVisibility = flags
                }
            }
        }
    }

    @JvmStatic
    fun getScreenWidth(): Int = Resources.getSystem().displayMetrics.widthPixels

    @JvmStatic
    fun getScreenHeight(): Int = Resources.getSystem().displayMetrics.heightPixels

    @JvmStatic
    fun getVersionCode(context: Context): Int {
        return try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionCode
        } catch (_: PackageManager.NameNotFoundException) {
            0
        }
    }

    @JvmStatic
    fun observeSoftKeyboardVisibility(rootView: View, callback: Callback<Boolean>) {
        val frame = Rect()
        var visible = false
        rootView.viewTreeObserver.addOnGlobalLayoutListener {
            rootView.getWindowVisibleDisplayFrame(frame)
            val screenHeight = rootView.rootView.height
            val keyboardVisible = screenHeight - frame.bottom > screenHeight * 0.15f
            if (keyboardVisible != visible) {
                visible = keyboardVisible
                callback.call(visible)
            }
        }
    }

    @JvmStatic
    fun findViewsWithClass(parent: ViewGroup, viewClass: Class<*>, outViews: ArrayList<View>) {
        for (index in 0 until parent.childCount) {
            val child = parent.getChildAt(index)
            val childClass = child.javaClass
            if (childClass == viewClass || childClass.superclass == viewClass) {
                outViews.add(child)
            } else if (child is ViewGroup) {
                findViewsWithClass(child, viewClass, outViews)
            }
        }
    }

    @JvmStatic
    fun getNativeLibDir(context: Context): String = context.applicationInfo.nativeLibraryDir
}
