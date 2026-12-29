package com.timeorganizer.usagetracker.capture

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.os.Bundle
import android.speech.RecognizerIntent
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputLayout
import com.timeorganizer.usagetracker.R
import com.timeorganizer.usagetracker.data.local.AuthPreferences
import kotlinx.coroutines.launch

/**
 * Quick capture's one field (prompt 18), over whatever was on screen: the Quick Settings tile and the launcher shortcut
 * open it, Enter or **Save** stores the thought, the back key or **Cancel** drops it. A share (`ACTION_SEND`,
 * `text/plain`) is stored at once with no field: choosing this app in the share sheet is the second tap.
 *
 * **Voice (prompt 44):** the field's mic, or [ACTION_VOICE] from the "Speak a thought" tile and shortcut, opens Android's own
 * speech window, so the app needs no microphone permission. What was heard goes into the field and is never saved by itself: a
 * misheard thought is a junk to-do.
 *
 * Translucent and in its own task, so it finishes back to the app it came over. Stores first ([CaptureSender.capture]
 * commits the row), says so, then finishes; sending is the queue's job.
 */
class CaptureActivity : AppCompatActivity() {

    private var field: EditText? = null
    private var dialog: AlertDialog? = null

    // A property, so it is registered again before a result reaches an activity recreated behind the speech window.
    private val speech = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { onSpeechResult(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.action == Intent.ACTION_SEND) {
            val draft = CaptureRules.shared(intent.getStringExtra(Intent.EXTRA_TEXT), intent.getStringExtra(Intent.EXTRA_SUBJECT))
            if (draft == null) {
                Toast.makeText(this, R.string.capture_share_empty, Toast.LENGTH_SHORT).show()
                finish()
            } else {
                save(draft)
            }
            return
        }
        // The manifest's configChanges keep a rotation, dark mode or font size from recreating this; anything else that does
        // (the process restored) brings the half-typed thought back, which is what the feature exists to keep.
        showField(savedInstanceState?.getCharSequence(STATE_TEXT))
        // Only the first time: a recreated activity may still be owed the result of the window it already opened.
        if (intent?.action == ACTION_VOICE && savedInstanceState == null) listen()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        field?.text?.let { outState.putCharSequence(STATE_TEXT, it.toString()) }
    }

    private fun showField(restored: CharSequence?) {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_capture, null)
        val field = view.findViewById<EditText>(R.id.etCapture)
        this.field = field
        // A few lines, so a spoken sentence can be read before it is saved. Not a multi-line input type: that one turns Enter
        // into a new line, and Enter saves.
        field.setHorizontallyScrolling(false)
        field.maxLines = FIELD_MAX_LINES
        if (restored != null) {
            field.setText(restored)
            field.setSelection(field.length())
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.capture_title)
            .setView(view)
            .setPositiveButton(R.string.capture_save, null)
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .create()
        this.dialog = dialog

        fun submit() {
            val draft = CaptureRules.typed(field.text?.toString()) ?: return
            dialog.dismiss()
            save(draft)
        }

        field.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else {
                false
            }
        }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { submit() }
        }
        setUpVoice(view)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        dialog.show()
        field.requestFocus()
    }

    /** The mic and the SK / EN switch, or neither on a phone with no speech app. */
    private fun setUpVoice(view: View) {
        // Needs the manifest's <queries> entry: without it this says "none" on a phone that has one.
        if (Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).resolveActivity(packageManager) == null) {
            hideVoice(view)
            return
        }
        view.findViewById<TextInputLayout>(R.id.tilCapture).setEndIconOnClickListener { listen() }
        val switch = view.findViewById<MaterialButtonToggleGroup>(R.id.voiceLanguage)
        switch.check(if (voiceLanguage() == VoiceLanguage.ENGLISH) R.id.btnVoiceEnglish else R.id.btnVoiceSlovak)
        switch.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) {
                val chosen = if (checkedId == R.id.btnVoiceEnglish) VoiceLanguage.ENGLISH else VoiceLanguage.SLOVAK
                CapturePreferences(this).languageTag = chosen.tag
            }
        }
    }

    private fun hideVoice(view: View) {
        view.findViewById<TextInputLayout>(R.id.tilCapture).endIconMode = TextInputLayout.END_ICON_NONE
        view.findViewById<View>(R.id.voiceLanguageRow).visibility = View.GONE
    }

    /** The phone's language from the system's own resources: this app's are narrowed to the languages it has strings for. */
    private fun voiceLanguage(): VoiceLanguage =
        VoiceRules.language(CapturePreferences(this).languageTag, Resources.getSystem().configuration.locales[0]?.language)

    /** Opens the speech window. The keyboard stays down from here on, until there turns out to be nothing to read. */
    private fun listen() {
        say(null)
        keyboard(up = false)
        val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, voiceLanguage().tag)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.capture_hint))
        try {
            speech.launch(request)
        } catch (_: ActivityNotFoundException) {
            dialog?.findViewById<View>(R.id.captureRoot)?.let { hideVoice(it) }
            say(R.string.voice_no_app)
            keyboard(up = true)
        }
    }

    private fun onSpeechResult(result: ActivityResult) {
        val field = field ?: return
        val heard = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        when (VoiceRules.outcome(result.resultCode, heard)) {
            VoiceOutcome.HEARD -> {
                field.setText(CaptureRules.joined(field.text?.toString(), heard))
                field.setSelection(field.length())
                keyboard(up = false)
            }
            VoiceOutcome.NOTHING -> {
                // The code only: what was heard, or half heard, is the user's own words.
                if (result.resultCode != RESULT_OK) Log.w(TAG, "The speech window ended with code ${result.resultCode}")
                say(R.string.voice_nothing_heard)
                keyboard(up = true)
            }
            VoiceOutcome.CANCELLED -> keyboard(up = true)
        }
    }

    /** The one quiet line under the field; `null` takes it away. */
    private fun say(line: Int?) {
        val note = dialog?.findViewById<TextView>(R.id.tvVoiceNote) ?: return
        note.visibility = if (line == null) View.GONE else View.VISIBLE
        if (line != null) note.setText(line)
    }

    /**
     * The dialog's soft input mode decides what the keyboard does when the window gets the focus back from the speech window;
     * the request below it is for a dialog that never lost it.
     */
    private fun keyboard(up: Boolean) {
        val window = dialog?.window ?: return
        val field = field ?: return
        window.setSoftInputMode(
            if (up) WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE else WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
        )
        val controller = WindowCompat.getInsetsController(window, field)
        if (up) {
            field.requestFocus()
            controller.show(WindowInsetsCompat.Type.ime())
        } else {
            controller.hide(WindowInsetsCompat.Type.ime())
        }
    }

    private fun save(draft: CaptureDraft) {
        val signedIn = AuthPreferences.get(this).isLoggedIn
        val app = applicationContext
        lifecycleScope.launch {
            CaptureSender.capture(app, draft)
            Toast.makeText(app, if (signedIn) R.string.capture_saved else R.string.capture_saved_signed_out, Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    companion object {
        const val ACTION_CAPTURE = "com.timeorganizer.usagetracker.capture.CAPTURE"

        /** The field with the speech window opened at once. An action, not an extra: `PendingIntent`s are told apart by it. */
        const val ACTION_VOICE = "com.timeorganizer.usagetracker.capture.VOICE"

        private const val TAG = "CaptureActivity"
        private const val STATE_TEXT = "capture_text"
        private const val FIELD_MAX_LINES = 5

        fun intent(context: Context): Intent =
            Intent(context, CaptureActivity::class.java).setAction(ACTION_CAPTURE)

        fun voiceIntent(context: Context): Intent =
            Intent(context, CaptureActivity::class.java).setAction(ACTION_VOICE)
    }
}
