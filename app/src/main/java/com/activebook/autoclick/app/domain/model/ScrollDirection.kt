package com.activebook.autoclick.app.domain.model

/**
 * The direction the **page** moves when AutoClick scrolls. `DOWN` means "see content further
 * down", so the finger swipes up — the same as scrolling a feed with a thumb.
 *
 * The mapping from direction to finger swipe lives only in
 * [com.activebook.autoclick.app.domain.geometry.ScrollGeometry]; nothing else flips it.
 */
enum class ScrollDirection { LEFT, RIGHT, UP, DOWN }