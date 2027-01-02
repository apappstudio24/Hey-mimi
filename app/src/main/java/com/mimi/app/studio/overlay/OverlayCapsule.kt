package com.mimi.app.studio.overlay

import android.content.Context
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import com.mimi.app.studio.ui.GlassCapsule
import com.mimi.app.studio.ui.GradientWaveform
import com.mimi.app.studio.ui.RobotAvatar
import com.mimi.app.studio.ui.theme.MimiCyan
import com.mimi.app.studio.ui.theme.MimiTextPrimary
import com.mimi.app.studio.ui.theme.MimiTextSecondary
import kotlinx.coroutines.flow.MutableStateFlow

/** Small shared state: true while the recognizer is listening (shows the bottom voice strip). */
object OverlayUiState {
    val listening = MutableStateFlow(false)

    fun setListening(value: Boolean) {
        listening.value = value
    }
}

/** Compact pill: about 180 by 36 dp, black glass, thin gradient border. */
@Composable
fun CapsuleCompact(modifier: Modifier = Modifier) {
    GlassCapsule(
        modifier = modifier
            .width(180.dp)
            .height(36.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
        borderWidth = 1.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RobotAvatar(size = 24.dp)
            Spacer(Modifier.width(6.dp))
            Text(
                text = "Mimi",
                color = MimiTextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            Icon(
                imageVector = Icons.Rounded.Favorite,
                contentDescription = "Mimi heart",
                tint = MimiCyan,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(6.dp))
            androidx.compose.foundation.Canvas(modifier = Modifier.size(7.dp)) {
                drawCircle(color = MimiCyan)
            }
        }
    }
}

/** Expanded pill on tap: about 330 by 64 dp, "Listening..." and "Offline Assistant" with a waveform. */
@Composable
fun CapsuleExpanded(modifier: Modifier = Modifier) {
    GlassCapsule(
        modifier = modifier
            .width(330.dp)
            .height(64.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
        borderWidth = 1.5.dp,
        glow = true,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RobotAvatar(size = 34.dp)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Listening...",
                    color = MimiTextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Offline Assistant",
                    color = MimiTextSecondary,
                    fontSize = 10.sp,
                )
            }
            Spacer(Modifier.width(8.dp))
            GradientWaveform(
                active = true,
                level = 0.5f,
                modifier = Modifier
                    .width(84.dp)
                    .height(22.dp),
            )
        }
    }
}

/** Bottom voice strip shown while wake or listening is active. */
@Composable
fun BottomVoiceStrip(modifier: Modifier = Modifier) {
    GlassCapsule(
        modifier = modifier
            .width(300.dp)
            .height(48.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
        borderWidth = 1.dp,
        glow = true,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "சொல்லுங்க பாஸ்... (Listening)",
                color = MimiTextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            GradientWaveform(
                active = true,
                level = 0.5f,
                modifier = Modifier
                    .width(64.dp)
                    .height(18.dp),
            )
        }
    }
}

/** Capsule content with tap to expand and long-press drag. */
@Composable
fun CapsuleOverlayContent(
    expanded: Boolean,
    onTap: () -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.pointerInput(Unit) {
            detectDragGesturesAfterLongPress(
                onDragStart = { },
                onDragEnd = { onDragEnd() },
                onDragCancel = { onDragEnd() },
                onDrag = { change, dragAmount ->
                    change.consume()
                    onDrag(dragAmount)
                },
            )
        },
    ) {
        if (expanded) {
            CapsuleExpanded()
        } else {
            CapsuleCompact()
        }
    }
}

/**
 * Compose view for overlay windows. It is its own lifecycle, saved-state and view-model owner
 * so Compose can run inside a Service.
 */
class CapsuleComposeView(
    context: Context,
    private val content: @Composable () -> Unit,
) : AbstractComposeView(context), LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry
    override val viewModelStore: ViewModelStore = ViewModelStore()

    init {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    override fun onDetachedFromWindow() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        super.onDetachedFromWindow()
    }

    fun destroyComposition() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        viewModelStore.clear()
    }

    @Composable
    override fun Content() {
        content()
    }
}
