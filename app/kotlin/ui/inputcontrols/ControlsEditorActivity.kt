package ui.inputcontrols

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import app.resources.R
import input.controls.ControlsProfile
import input.controls.InputControlsManager
import platform.AppUtils
import ui.UiStrings
import ui.toast.WinToast

/** Full-screen version of the shared in-game controls editor. */
class ControlsEditorActivity : AppCompatActivity() {
    private var controller: ControlsEditorController? = null

    public override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppUtils.hideSystemUI(this)
        setContentView(R.layout.controls_editor_activity)

        val profileId = intent.getIntExtra("profile_id", 0)
        val profile = InputControlsManager.loadProfile(this, ControlsProfile.getProfileFile(this, profileId))
        if (profile == null) {
            Log.e("ControlsEditor", "Profile not found for id=$profileId")
            WinToast.show(this, UiStrings.get(R.string.ui_no_profile_selected), Toast.LENGTH_SHORT)
            finish()
            return
        }

        val container = findViewById<FrameLayout>(R.id.FLContainer)
        controller = ControlsEditorController(this, container, profile, false, ::finish)
        if (intent.getBooleanExtra("open_profile_appearance", false)) {
            container.post { controller?.openProfileAppearance() }
        }
    }

    override fun onPause() {
        controller?.flush()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        controller?.showMixWarningIfNeeded()
    }

    override fun onDestroy() {
        controller?.release()
        super.onDestroy()
    }

    override fun finish() {
        val result = Intent().putExtra("profile_id", controller?.getProfileId() ?: -1)
        setResult(Activity.RESULT_OK, result)
        super.finish()
        overridePendingTransition(R.anim.shared_axis_pop_enter, R.anim.shared_axis_pop_exit)
    }
}
