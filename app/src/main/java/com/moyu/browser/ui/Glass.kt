package com.moyu.browser.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 液态玻璃（Liquid Glass）视觉封装，纯 Compose 实现、零第三方依赖。
 *
 * 观感构成：
 *  - 半透明染色（tint）：让底层内容隐约透出；
 *  - 顶部高光 → 底部冷反射的竖向渐变：模拟透镜边缘折射与厚度；
 *  - 半透明白描边：玻璃切边；
 *  - 外阴影：浮起层次；
 *  - 按压弹性缩放（spring）：液态回弹手感。
 *
 * 不依赖 RenderEffect，全 API 兼容，避免 Compose 版本冲突。
 */
object Glass {

    val LightTint = Color(0xCCFFFFFF)
    val DarkTint = Color(0xB31E1E24)
    val EdgeLight = Color(0x99FFFFFF)
    val EdgeMid = Color(0x1AFFFFFF)
    val EdgeDark = Color(0x4DFFFFFF)

    @Composable
    fun panel(
        tint: Color,
        shape: Shape = RoundedCornerShape(20.dp),
        elevation: Dp = 10.dp,
        borderWidth: Dp = 1.dp,
        pressScale: Float = 0.96f,
        interactionSource: MutableInteractionSource? = null
    ): Modifier {
        val source = interactionSource ?: remember { MutableInteractionSource() }
        val pressed by source.collectIsPressedAsState()
        val scale by animateFloatAsState(
            targetValue = if (pressed) pressScale else 1f,
            animationSpec = spring(stiffness = 420f, dampingRatio = 0.5f),
            label = "glassPress"
        )

        return Modifier
            .shadow(elevation, shape, clip = true)
            .graphicsLayer {
                this.shape = shape
                clip = true
                scaleX = scale
                scaleY = scale
            }
            .drawBehind {
                val w = size.width
                val h = size.height
                drawRect(tint)
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(EdgeLight, EdgeMid, Color.Transparent, EdgeDark),
                        startY = 0f,
                        endY = h
                    )
                )
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(EdgeLight, EdgeDark, EdgeLight),
                        start = Offset(0f, 0f),
                        end = Offset(w, h)
                    ),
                    style = Stroke(borderWidth.toPx())
                )
            }
    }
}

/** 玻璃面板容器：内部内容自动套用玻璃视觉 */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    tint: Color,
    shape: Shape = RoundedCornerShape(20.dp),
    elevation: Dp = 10.dp,
    content: @Composable () -> Unit
) {
    Box(modifier = modifier.background(Color.Transparent).then(Glass.panel(tint, shape, elevation))) {
        content()
    }
}
