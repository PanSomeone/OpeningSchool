package com.openschedule.core.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Material 3 原味交互 + 高辨识度亚克力（Acrylic）半透明卡片容器：
 * 在深色/浅色模式与各类图片壁纸下均保持清晰文字与卡片边界对比度。
 */
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    alpha: Float = 0.92f,
    shadowElevation: Dp = 6.dp,
    content: @Composable () -> Unit,
) {
    val isDark = LocalIsDarkTheme.current
    val shape = RoundedCornerShape(cornerRadius)
    val baseColor = if (isDark) {
        Color(0xFF171B24).copy(alpha = alpha.coerceIn(0.88f, 0.96f))
    } else {
        Color(0xFFF8FAFD).copy(alpha = alpha.coerceIn(0.90f, 0.97f))
    }
    val highlightBrush = Brush.verticalGradient(
        colors = if (isDark) {
            listOf(Color.White.copy(alpha = 0.08f), Color.Transparent)
        } else {
            listOf(Color.White.copy(alpha = 0.35f), Color.Transparent)
        },
    )
    val borderColor = if (isDark) {
        Color.White.copy(alpha = 0.22f)
    } else {
        Color(0xFF94A3B8).copy(alpha = 0.34f)
    }

    Surface(
        modifier = modifier,
        shape = shape,
        color = baseColor,
        shadowElevation = shadowElevation,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Box(modifier = Modifier.background(highlightBrush)) {
            content()
        }
    }
}

/**
 * 安卓原味 Material 3 分段页签切换条（高对比亚克力底座 + 主题色指示器）。
 */
@Composable
fun LiquidGlassTabBar(
    titles: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalIsDarkTheme.current
    LiquidGlassSurface(
        modifier = modifier,
        cornerRadius = 16.dp,
        alpha = if (isDark) 0.93f else 0.96f,
        shadowElevation = 5.dp,
    ) {
        Row(
            modifier = Modifier.padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            titles.forEachIndexed { i, title ->
                val selected = i == selectedIndex
                val pillShape = RoundedCornerShape(12.dp)
                val pillBg = if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    Color.Transparent
                }
                val textColor = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(pillShape)
                        .background(pillBg)
                        .clickable { onSelect(i) }
                        .padding(horizontal = 8.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = textColor,
                    )
                }
            }
        }
    }
}
