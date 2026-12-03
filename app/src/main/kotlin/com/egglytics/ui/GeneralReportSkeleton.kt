package com.egglytics.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun GeneralReportSkeleton() {
    val pulse = rememberInfiniteTransition(label = "Carga del resumen").animateFloat(
        initialValue = 0.48f, targetValue = 0.78f,
        animationSpec = infiniteRepeatable(tween(950), RepeatMode.Reverse), label = "Opacidad",
    )
    val shimmer = Modifier.graphicsLayer { alpha = pulse.value }
    Column(
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = "Cargando resumen general"
            progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
        },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(shape = panelShape, color = egglyticsColors.primary) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SkeletonBar(shimmer, 0.55f, 18.dp, egglyticsColors.onPrimary)
                SkeletonBar(shimmer, 0.40f, 32.dp, egglyticsColors.onPrimary)
            }
        }
        Surface(shape = panelShape, color = egglyticsColors.surface) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SkeletonBar(shimmer, 0.45f, 20.dp)
                repeat(3) { SkeletonBar(shimmer, 1f, 52.dp) }
            }
        }
        Surface(shape = panelShape, color = egglyticsColors.surface) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SkeletonBar(shimmer, 0.64f, 20.dp)
                SkeletonBar(shimmer, 0.40f, 32.dp)
                SkeletonBar(shimmer, 0.86f, 16.dp)
            }
        }
    }
}

@Composable
private fun SkeletonBar(animation: Modifier, fraction: Float, height: Dp, color: Color = egglyticsColors.outline.copy(alpha = 0.26f)) {
    Spacer(Modifier.fillMaxWidth(fraction).height(height).then(animation).background(color, fieldShape))
}
