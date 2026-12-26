package org.fossify.home.dikciz.ui

import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat

/**
 * PL-9.7: the edges content must stay out of. System bars and the camera cut-out together: in landscape a cut-out
 * takes a side that no bar covers. The keyboard is separate, because each surface answers it differently.
 */
internal fun WindowInsetsCompat.uiEdgeInsets(): Insets =
    getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
