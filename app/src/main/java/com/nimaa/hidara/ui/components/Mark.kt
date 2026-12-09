package com.nimaa.hidara.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nimaa.hidara.R

/** Shared full-color Harmon brand artwork. */
@Composable
fun Mark(modifier: Modifier = Modifier, size: Dp = 28.dp) {
    Image(painterResource(R.drawable.harmon_intro_icon), contentDescription = "Harmon", modifier = modifier.size(size))
}
