package com.demircantv.app.ui.tablet

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.material3.ripple
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * With a remote, the one thing in focus must be plain to see from the sofa: every clickable that
 * uses the default indication gets a lighter ground and a white frame while focused, over the
 * usual ripple. Provided as LocalIndication when the remote-control behaviour is on.
 */
object FocusRing : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = FocusRingNode(interactionSource)

    override fun equals(other: Any?) = other === this

    override fun hashCode() = System.identityHashCode(this)
}

private class FocusRingNode(private val interactions: InteractionSource) : DelegatingNode(), DrawModifierNode {
    private var focused = false

    init {
        delegate(ripple().create(interactions))
    }

    override fun onAttach() {
        coroutineScope.launch {
            val open = ArrayList<FocusInteraction.Focus>()
            interactions.interactions.collect { i ->
                when (i) {
                    is FocusInteraction.Focus -> open += i
                    is FocusInteraction.Unfocus -> open -= i.focus
                }
                val now = open.isNotEmpty()
                if (now != focused) {
                    focused = now
                    invalidateDraw()
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (!focused) return
        drawRect(Color.White.copy(alpha = 0.16f))
        // Inside the bounds: a clip before the clickable rounds it with the element.
        val width = 3.dp.toPx()
        drawRect(Color.White, topLeft = Offset(width / 2, width / 2), size = Size(size.width - width, size.height - width), style = Stroke(width))
    }
}
