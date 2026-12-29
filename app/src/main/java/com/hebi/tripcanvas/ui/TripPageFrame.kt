package com.hebi.tripcanvas.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.icons.TripIcons
import com.hebi.tripcanvas.designsystem.responsive.TripAdaptiveContainer
import com.hebi.tripcanvas.designsystem.responsive.TripWindowWidth
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSizes
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing

@Composable
fun TripPageFrame(
    title: String,
    onBack: (() -> Unit)? = null,
    trailingActions: @Composable RowScope.() -> Unit = {},
    bottomAction: (@Composable ColumnScope.() -> Unit)? = null,
    contentSpacing: Dp = TripSpacing.lg,
    compactHeader: Boolean = false,
    viewSwitcher: (@Composable () -> Unit)? = null,
    tripName: String? = null,
    floatingAction: (@Composable () -> Unit)? = null,
    contentScrollState: ScrollState = rememberScrollState(),
    contentOwnsScroll: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = TripDesign.palette
    val density = LocalDensity.current
    val floatButton = floatingAction != null && density.fontScale < 1.6f &&
        WindowInsets.ime.getBottom(density) == 0
    var buttonHeight by remember { mutableIntStateOf(0) }
    Surface(modifier = Modifier.fillMaxSize(), color = palette.background) {
        TripAdaptiveContainer(
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
        ) { width ->
            val horizontalGutter = if (width == TripWindowWidth.Compact) {
                TripSizes.compactGutter
            } else {
                TripSizes.expandedGutter
            }
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = if (compactHeader) TripSizes.minimumTouchTarget else 56.dp)
                        .padding(horizontal = horizontalGutter),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                ) {
                    if (onBack != null) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.size(TripSizes.minimumTouchTarget)
                        ) {
                            Icon(
                                imageVector = TripIcons.Back,
                                contentDescription = "뒤로",
                                tint = palette.textPrimary
                            )
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = if (compactHeader || tripName != null) MaterialTheme.typography.titleLarge
                                else MaterialTheme.typography.headlineSmall,
                            color = palette.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!tripName.isNullOrBlank()) {
                            Text(
                                text = tripName,
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    trailingActions()
                }
                if (viewSwitcher != null) {
                    Box(
                        Modifier.widthIn(max = TripSizes.maximumContentWidth).fillMaxWidth()
                            .align(Alignment.CenterHorizontally)
                            .padding(start = horizontalGutter, end = horizontalGutter, bottom = TripSpacing.xs)
                    ) { viewSwitcher() }
                } else {
                    TripDivider()
                }
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (contentOwnsScroll) Modifier else Modifier.verticalScroll(contentScrollState))
                            .padding(
                                start = horizontalGutter, end = horizontalGutter,
                                top = if (contentOwnsScroll) 0.dp else contentSpacing,
                                bottom = when {
                                    contentOwnsScroll -> 0.dp
                                    floatButton -> with(density) { buttonHeight.toDp() } + TripSpacing.sm + TripSpacing.xs
                                    else -> contentSpacing
                                }
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Column(
                            modifier = Modifier
                                .widthIn(max = TripSizes.maximumContentWidth)
                                .fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(contentSpacing),
                            content = content
                        )
                    }
                    if (floatButton && floatingAction != null) {
                        Box(
                            Modifier.align(Alignment.BottomCenter)
                                .padding(start = horizontalGutter, end = horizontalGutter, bottom = TripSpacing.sm)
                                .widthIn(max = TripSizes.maximumContentWidth).fillMaxWidth()
                                .onSizeChanged { buttonHeight = it.height },
                            contentAlignment = Alignment.CenterEnd
                        ) { floatingAction() }
                    }
                }
                if (floatingAction != null && !floatButton) {
                    Box(
                        Modifier.align(Alignment.CenterHorizontally)
                            .padding(horizontal = horizontalGutter, vertical = TripSpacing.xs)
                            .widthIn(max = TripSizes.maximumContentWidth).fillMaxWidth(),
                        propagateMinConstraints = true
                    ) { floatingAction() }
                }
                if (bottomAction != null) {
                    Column(
                        modifier = Modifier.widthIn(max = TripSizes.maximumContentWidth).fillMaxWidth()
                            .align(Alignment.CenterHorizontally)
                            .padding(horizontal = horizontalGutter, vertical = TripSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                        content = bottomAction
                    )
                }
            }
        }
    }
}
