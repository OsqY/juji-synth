package com.jujidaw.ui.keyboard

/**
 * Converts a touch Y position in the full chromatic grid into the cell-local Y coordinate
 * (`0f..cellHeightPx`) for [rowFromTop], preventing rows 1..N from clamping to minimum velocity.
 */
fun chromaticCellLocalY(
    touchY: Float,
    rowFromTop: Int,
    cellHeightPx: Float,
): Float {
    if (!cellHeightPx.isFinite() || cellHeightPx <= 0f) return 0f
    if (!touchY.isFinite()) return cellHeightPx * 0.5f
    val localY = touchY - rowFromTop * cellHeightPx
    return localY.coerceIn(0f, cellHeightPx)
}

/**
 * Visual hit intensity (`0f..1f`) matching [com.jujidaw.ui.pads.PadsViewModel.onPadDown],
 * where touching near the top (`normalizedY = 0f`) produces maximum velocity/brightness (`1f`).
 */
fun padVisualIntensityFromNormalizedY(normalizedY: Float): Float {
    if (normalizedY.isNaN()) return 0.5f
    return (1f - normalizedY.coerceIn(0f, 1f)).coerceIn(0f, 1f)
}
