package com.minrime.ime.service

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.minrime.ime.MinRimeApplication
import com.minrime.ime.core.EnterAction
import com.minrime.ime.core.ImeActionSink
import com.minrime.ime.core.ImeController
import com.minrime.ime.data.AppContainer
import com.minrime.ime.ui.KeyboardRoot
import com.minrime.ime.ui.SettingsActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Android 16+ InputMethodService shell.
 * Zero vibration, zero voice/audio, zero dangerous permissions.
 */
class MinRimeService :
    InputMethodService(),
    LifecycleOwner,
    SavedStateRegistryOwner,
    ImeActionSink {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var container: AppContainer
    private lateinit var controller: ImeController
    private var clipboardManager: ClipboardManager? = null

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        captureCurrentClipboard()
    }

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    override fun onCreate() {
        super.onCreate()
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED

        container = (application as MinRimeApplication).container
        controller = ImeController(container.rimeEngine, this)

        clipboardManager = getSystemService(ClipboardManager::class.java)
        clipboardManager?.addPrimaryClipChangedListener(clipListener)

        serviceScope.launch {
            val prefs = container.prefs.settingsFlow.first()
            container.rimeEngine.initialize(prefs.activeSchemaId, prefs.fuzzyPinyin)
        }
    }

    override fun onCreateInputView(): View {
        window?.window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(this)
            decor.setViewTreeSavedStateRegistryOwner(this)
        }

        val root = FrameLayout(this).apply {
            setBackgroundColor(0xFF121316.toInt())
            setViewTreeLifecycleOwner(this@MinRimeService)
            setViewTreeSavedStateRegistryOwner(this@MinRimeService)
        }
        val composeView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                KeyboardRoot(
                    controller = controller,
                    container = container,
                    scope = serviceScope,
                )
            }
        }

        // Android 16 native WindowInsets for gesture/navigation bar bottom inset.
        root.setOnApplyWindowInsetsListener { view, insets ->
            val navBottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            view.setPadding(0, 0, 0, navBottom)
            insets
        }
        root.addView(
            composeView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        return root
    }

    override fun onStartInputView(editorInfo: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(editorInfo, restarting)
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        captureCurrentClipboard()

        val info = editorInfo ?: return
        serviceScope.launch {
            controller.onStartInput(info.inputType, info.imeOptions)
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        serviceScope.launch {
            controller.onFinishInput()
        }
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
    }

    override fun onDestroy() {
        clipboardManager?.removePrimaryClipChangedListener(clipListener)
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        serviceScope.cancel()
        super.onDestroy()
    }

    // --- ImeActionSink implementation ---

    override fun commitText(text: String) {
        currentInputConnection?.commitText(text, 1)
    }

    override fun setComposingText(text: String) {
        currentInputConnection?.setComposingText(text, 1)
    }

    override fun finishComposingText() {
        currentInputConnection?.finishComposingText()
    }

    override fun deleteBackward() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            ic.deleteSurroundingTextInCodePoints(1, 0)
        }
    }

    override fun deleteForward() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            ic.deleteSurroundingTextInCodePoints(0, 1)
        }
    }

    override fun sendKeyEvent(keyCode: Int, metaState: Int) {
        val ic = currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, metaState))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, metaState))
    }

    override fun performContextMenuAction(actionId: Int): Boolean {
        return currentInputConnection?.performContextMenuAction(actionId) == true
    }

    override fun performEnterAction(action: EnterAction) {
        val ic = currentInputConnection ?: return
        val editorAction = when (action) {
            EnterAction.GO -> EditorInfo.IME_ACTION_GO
            EnterAction.SEARCH -> EditorInfo.IME_ACTION_SEARCH
            EnterAction.SEND -> EditorInfo.IME_ACTION_SEND
            EnterAction.NEXT -> EditorInfo.IME_ACTION_NEXT
            EnterAction.DONE -> EditorInfo.IME_ACTION_DONE
            EnterAction.DEFAULT -> {
                sendKeyEvent(KeyEvent.KEYCODE_ENTER)
                return
            }
        }
        if (!ic.performEditorAction(editorAction)) {
            sendKeyEvent(KeyEvent.KEYCODE_ENTER)
        }
    }

    override fun hideKeyboard() {
        requestHideSelf(0)
    }

    override fun showInputMethodPicker() {
        getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
    }

    override fun openSettingsActivity(action: String?) {
        val intent = Intent(this, SettingsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (!action.isNullOrBlank()) {
                putExtra(SettingsActivity.EXTRA_ACTION, action)
            }
        }
        startActivity(intent)
    }

    private fun captureCurrentClipboard() {
        val cm = clipboardManager ?: return
        val clip = runCatching { cm.primaryClip }.getOrNull() ?: return
        if (clip.itemCount == 0) return
        val isSensitive = clip.description.extras
            ?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) == true
        if (isSensitive) return
        val text = clip.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        if (text.isNotBlank()) {
            container.clipboard.record(text)
        }
    }
}
