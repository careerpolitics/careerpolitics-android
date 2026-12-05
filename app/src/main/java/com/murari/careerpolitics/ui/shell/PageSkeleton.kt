package com.murari.careerpolitics.ui.shell

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class PageSkeletonKind { FEED, ARTICLE }

/** Grey blocks in the shape of the page being loaded, pulsing gently; [topPx]/[bottomPx]: room for the app's bars. */
@Composable
fun PageSkeleton(kind: PageSkeletonKind, background: Color, topPx: Int, bottomPx: Int) {
    val pulse by rememberInfiniteTransition(label = "skeleton").animateFloat(
        initialValue = 1f,
        targetValue = 0.45f,
        animationSpec = infiniteRepeatable(tween(800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse"
    )
    val density = LocalDensity.current
    Column(
        Modifier
            .fillMaxSize()
            .background(background)
            .padding(top = with(density) { topPx.toDp() }, bottom = with(density) { bottomPx.toDp() })
            .alpha(pulse)
    ) {
        when (kind) {
            PageSkeletonKind.FEED -> repeat(3) { FeedCardSkeleton() }
            PageSkeletonKind.ARTICLE -> ArticleSkeleton()
        }
    }
}

@Composable
private fun FeedCardSkeleton() {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AuthorRow()
        Block(width = 1f, height = 20.dp)
        Block(width = 0.7f, height = 20.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(3) { Block(width = 56.dp, height = 14.dp) }
        }
    }
}

@Composable
private fun ArticleSkeleton() {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Block(width = 1f, height = 0.dp, modifier = Modifier.aspectRatio(2f), shape = RoundedCornerShape(8.dp))
        AuthorRow()
        Block(width = 1f, height = 28.dp)
        Block(width = 0.6f, height = 28.dp)
        Spacer(Modifier.height(4.dp))
        repeat(2) {
            listOf(1f, 0.95f, 1f, 0.85f, 0.5f).forEach { Block(width = it, height = 14.dp) }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun AuthorRow() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Block(width = 110.dp, height = 12.dp)
            Block(width = 70.dp, height = 10.dp)
        }
    }
}

@Composable
private fun Block(
    width: Float,
    height: Dp,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(4.dp)
) {
    Box(
        modifier
            .fillMaxWidth(width)
            .then(if (height > 0.dp) Modifier.height(height) else Modifier)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
    )
}

@Composable
private fun Block(width: Dp, height: Dp) {
    Box(
        Modifier
            .width(width)
            .height(height)
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    )
}
