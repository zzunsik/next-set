package io.github.zzunsik.nextset.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import org.junit.Assert.assertEquals
import org.junit.Test

class PredictiveBackPreviewTest {
    @Test
    fun predictiveBackHasNoPreviewMotion() {
        val transform = noPredictiveBackPreview()

        assertEquals(EnterTransition.None, transform.targetContentEnter)
        assertEquals(ExitTransition.None, transform.initialContentExit)
    }
}
