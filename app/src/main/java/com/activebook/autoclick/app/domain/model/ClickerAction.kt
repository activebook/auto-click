package com.activebook.autoclick.app.domain.model

/**
 * What one repeat of the loop does: one tap at the target, or one swipe scroll in the chosen
 * direction. Chosen while idle; a running session keeps the action it started with.
 */
enum class ClickerAction { TAP, SCROLL }