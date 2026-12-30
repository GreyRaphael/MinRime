package com.minrime.ime.service

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Region
import android.graphics.drawable.ColorDrawable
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
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Android 16+ InputMethodService shell.
 * Zero vibration, zero voice/audio, zero dangerous permissions.
 */
class MinRimeService :
    InputMethodService(),
    LifecycleOwner,
    ViewModelStoreOwner,
    SavedStateRegistryOwner,
    ImeActionSink {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val savedStateController = SavedStateRegistryController.create(this)
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val bottomInsetPx = MutableStateFlow(0)

    private lateinit var container: AppContainer
    private lateinit var controller: ImeController
    private var clipboardManager: ClipboardManager? = null
    private var rootViewRef: View? = null
    private val keyboardBodyBoundsPx = Rect()
    private val preeditTabBoundsPx = Rect()

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        captureCurrentClipboard()
    }

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    override fun onCreate() {
        super.onCreate()
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        attachWindowTreeOwners()
        // Move immediately to STARTED so Compose WindowRecomposer frame clock is active on first frame.
        lifecycleRegistry.currentState = Lifecycle.State.STARTED

        container = (application as MinRimeApplication).container
        controller = ImeController(container.rimeEngine, this)

        clipboardManager = getSystemService(ClipboardManager::class.java)
        clipboardManager?.addPrimaryClipChangedListener(clipListener)

        serviceScope.launch {
            val prefs = container.prefs.settingsFlow.first()
            controller.setEnglishCandidatesEnabled(prefs.englishCandidatesEnabled)
            container.rimeEngine.initialize(prefs.activeSchemaId, prefs.fuzzyPinyin, prefs.rimeFeatures)
            container.prefs.settingsFlow.collect { updated ->
                controller.setEnglishCandidatesEnabled(updated.englishCandidatesEnabled)
            }
        }
    }

    override fun onCreateInputView(): View {
        attachWindowTreeOwners()

        val root = FrameLayout(this).apply {
            isForceDarkAllowed = false
            setBackgroundColor(Color.TRANSPARENT)
            setViewTreeLifecycleOwner(this@MinRimeService)
            setViewTreeViewModelStoreOwner(this@MinRimeService)
            setViewTreeSavedStateRegistryOwner(this@MinRimeService)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            )
        }

        val composeView = ComposeView(this).apply {
            isForceDarkAllowed = false
            setBackgroundColor(Color.TRANSPARENT)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                KeyboardRoot(
                    controller = controller,
                    container = container,
                    scope = serviceScope,
                    bottomInsetPxFlow = bottomInsetPx,
                    onKeyboardBodyBoundsChanged = { updateKeyboardBodyBounds(it) },
                    onPreeditTabBoundsChanged = { updatePreeditTabBounds(it) },
                )
            }
        }

        root.setOnApplyWindowInsetsListener { view, insets ->
            val nav = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            val gesture = insets.getInsets(WindowInsets.Type.mandatorySystemGestures()).bottom
            bottomInsetPx.value = maxOf(nav, gesture)
            view.onApplyWindowInsets(insets)
        }

        root.addView(
            composeView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        rootViewRef = root
        return root
    }

    override fun onWindowShown() {
        super.onWindowShown()
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        rootViewRef?.requestApplyInsets()
    }

    override fun onStartInputView(editorInfo: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(editorInfo, restarting)
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        rootViewRef?.requestApplyInsets()
        captureCurrentClipboard()

        val info = editorInfo ?: return
        serviceScope.launch {
            controller.onStartInput(info.inputType, info.imeOptions)
        }
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        if (keyboardBodyBoundsPx.isEmpty) return

        // Anchor app content inset strictly to the main keyboard body so the floating preedit
        // ear-tab never shifts/resizes the underlying app, while remaining transparent & click-through
        // everywhere to the right of the tab.
        outInsets.contentTopInsets = keyboardBodyBoundsPx.top
        outInsets.visibleTopInsets = keyboardBodyBoundsPx.top
        if (!preeditTabBoundsPx.isEmpty) {
            outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
            outInsets.touchableRegion.set(keyboardBodyBoundsPx)
            outInsets.touchableRegion.op(preeditTabBoundsPx, Region.Op.UNION)
        } else {
            outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_VISIBLE
        }
    }

    private fun updateKeyboardBodyBounds(bounds: Rect) {
        if (keyboardBodyBoundsPx == bounds) return
        keyboardBodyBoundsPx.set(bounds)
        rootViewRef?.invalidate()
    }

    private fun updatePreeditTabBounds(bounds: Rect) {
        if (preeditTabBoundsPx == bounds) return
        preeditTabBoundsPx.set(bounds)
        rootViewRef?.invalidate()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        preeditTabBoundsPx.setEmpty()
        serviceScope.launch {
            controller.onFinishInput()
        }
        // Keep lifecycle at STARTED (not CREATED) so Compose stays warm across IME hide/show cycles.
        lifecycleRegistry.currentState = Lifecycle.State.STARTED
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        preeditTabBoundsPx.setEmpty()
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            lifecycleRegistry.currentState = Lifecycle.State.STARTED
        }
    }

    override fun onDestroy() {
        clipboardManager?.removePrimaryClipChangedListener(clipListener)
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        store.clear()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun attachWindowTreeOwners() {
        window?.window?.let { win ->
            win.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            win.decorView.let { decor ->
                decor.setViewTreeLifecycleOwner(this@MinRimeService)
                decor.setViewTreeViewModelStoreOwner(this@MinRimeService)
                decor.setViewTreeSavedStateRegistryOwner(this@MinRimeService)
            }
        }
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
