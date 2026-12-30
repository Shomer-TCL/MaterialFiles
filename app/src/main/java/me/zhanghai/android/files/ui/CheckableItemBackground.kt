/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import me.zhanghai.android.files.R
import androidx.annotation.Dimension
import androidx.appcompat.graphics.drawable.AnimatedStateListDrawableCompat
import me.zhanghai.android.files.util.asColor
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelOffset
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.shortAnimTime
import me.zhanghai.android.files.util.withModulatedAlpha

object CheckableItemBackground {
    // Phone's listCardBackground and ShomerRing: 6dp card, no elevation, 2dp focus edge.
    // Unlike the upstream animated wash, focus has the exact opaque Shomer fill and
    // never leaves a grey animation trail when a D-pad traverses several rows.
    fun shomerCard(context: Context): Drawable {
        val card = ContextCompat.getColor(context, R.color.shomer_card_surface)
        val accent = context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
        val defaultAccent = ContextCompat.getColor(context, R.color.color_primary)
        val focus = if (accent == defaultAccent) ContextCompat.getColor(context, R.color.shomer_card_focus)
            else ColorUtils.blendARGB(card, accent, .19f)
        val selected = ColorUtils.blendARGB(card, accent, .12f)
        val focusedSelected = if (accent == defaultAccent) ContextCompat.getColor(context, R.color.shomer_card_focus_selected)
            else ColorUtils.blendARGB(card, accent, .34f)
        fun shape(fill: Int, ring: Boolean = false) = GradientDrawable().apply {
            cornerRadius = context.dpToDimension(6f)
            setColor(fill)
            if (ring) setStroke(context.dpToDimensionPixelOffset(2f).coerceAtLeast(2), accent)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_checked, android.R.attr.state_focused), shape(focusedSelected, true))
            addState(intArrayOf(android.R.attr.state_focused), shape(focus, true))
            addState(intArrayOf(android.R.attr.state_checked), shape(selected))
            addState(intArrayOf(android.R.attr.state_pressed), shape(focus, true))
            addState(intArrayOf(), shape(card))
        }
    }

    // We need an <animated-selector> (AnimatedStateListDrawable) with an item drawable referencing
    // a ColorStateList that adds an alpha to our primary color, which is a theme attribute. We
    // currently don't have any compat handling for ColorStateList inside drawable on pre-23,
    // although AppCompatResources do have compat handling for inflating ColorStateList directly.
    // Note that the <selector>s used in Material Components are color resources, so they are
    // inflated as ColorStateList instead of StateListDrawable and don't have this problem.
    @SuppressLint("RestrictedApi")
    fun create(
        @Dimension(unit = Dimension.DP) insetDp: Float,
        @Dimension(unit = Dimension.DP) cornerSizeDp: Float,
        context: Context
    ): Drawable =
        AnimatedStateListDrawableCompat().apply {
            val shortAnimTime = context.shortAnimTime
            setEnterFadeDuration(shortAnimTime)
            setExitFadeDuration(shortAnimTime)
            val checkedDrawable = GradientDrawable().apply {
                cornerRadius = context.dpToDimension(cornerSizeDp)
                val primaryColor = context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
                setColor(primaryColor.asColor().withModulatedAlpha(0.12f).value)
                setStroke(2 * context.dpToDimensionPixelOffset(insetDp), Color.TRANSPARENT)
            }
            // Shomer: keypad phones have no touch, so the focused row must be easy to see: it gets
            // its own fill (stronger when it is also checked).
            // Shomer modern look: plus a 2dp outline in the accent colour.
            fun fill(alpha: Float): Drawable = InsetDrawable(GradientDrawable().apply {
                cornerRadius = context.dpToDimension(cornerSizeDp)
                val primaryColor = context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
                setColor(primaryColor.asColor().withModulatedAlpha(alpha).value)
                setStroke(context.dpToDimensionPixelOffset(2f), primaryColor)
            }, context.dpToDimensionPixelOffset(insetDp))
            addState(
                intArrayOf(android.R.attr.state_checked, android.R.attr.state_focused), fill(0.32f)
            )
            addState(intArrayOf(android.R.attr.state_checked), checkedDrawable)
            addState(intArrayOf(android.R.attr.state_focused), fill(0.20f))
            addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
        }
}
