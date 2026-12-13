package com.zhisheng.weather.ui.home

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf

private val LocalClassicHourlyScroll = staticCompositionLocalOf<LazyListState?> { null }

/** Owned by the keyed city page, above the vertically recycled hourly module. */
@Composable
internal fun ProvideClassicHourlyScroll(content: @Composable () -> Unit) {
    val state = rememberLazyListState()
    CompositionLocalProvider(LocalClassicHourlyScroll provides state, content = content)
}

@Composable
internal fun classicHourlyScrollState(): LazyListState =
    LocalClassicHourlyScroll.current ?: rememberLazyListState()
