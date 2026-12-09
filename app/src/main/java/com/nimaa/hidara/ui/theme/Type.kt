package com.nimaa.hidara.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.nimaa.hidara.R

@OptIn(ExperimentalTextApi::class)
private fun variable(res: Int, weight: Int) = Font(
    resId = res,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** The one family, as on desktop. */
val Figtree = FontFamily(
    variable(R.font.figtree, 400),
    variable(R.font.figtree, 500),
    variable(R.font.figtree, 600),
    variable(R.font.figtree, 700),
    variable(R.font.figtree, 800),
)

/** Only for the wordmark. */
val Unbounded = FontFamily(variable(R.font.unbounded, 600))

private fun style(size: Int, weight: Int, line: Int, tracking: Double = 0.0) = TextStyle(
    fontFamily = Figtree,
    fontWeight = FontWeight(weight),
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tracking.em,
)

/**
 * A music app's type scale: a big bold title at the top of each page, bold
 * section headings, and quiet 16 and 13 for everything in a list. Large sizes
 * pull in, small ones open up a little, so both read as the same voice.
 */
val HidaraType = Typography(
    // Large page title: "Home", "Library"
    displayLarge = style(34, 800, 40, -0.022),
    displaySmall = style(34, 800, 40, -0.022),
    // An album or artist's name in its header
    headlineLarge = style(28, 800, 33, -0.018),
    // Section headings: "Recently played"
    headlineMedium = style(22, 700, 27, -0.012),
    // Sheet and dialog titles
    headlineSmall = style(20, 700, 25, -0.01),
    // Now Playing title, prominent rows
    titleLarge = style(18, 700, 23, -0.006),
    // Row titles
    titleMedium = style(16, 500, 21, -0.002),
    titleSmall = style(15, 600, 20),
    // Search input, settings rows
    bodyLarge = style(17, 400, 22, -0.002),
    // Default copy
    bodyMedium = style(15, 400, 21),
    // Secondary lines
    bodySmall = style(13, 400, 17, 0.004),
    // Buttons
    labelLarge = style(15, 600, 20),
    // Captions, tab labels
    labelMedium = style(12, 500, 16, 0.01),
    // Group headers (upper case), badges
    labelSmall = style(11, 600, 14, 0.03),
)

val WordmarkStyle = TextStyle(
    fontFamily = Unbounded,
    fontWeight = FontWeight(600),
    fontSize = 22.sp,
    lineHeight = 26.sp,
    letterSpacing = (-0.02).em,
)
