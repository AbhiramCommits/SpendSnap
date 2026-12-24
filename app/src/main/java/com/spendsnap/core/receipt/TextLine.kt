package com.spendsnap.core.receipt

import kotlinx.serialization.Serializable

/** A piece of recognised text and its place on the photo in pixels. */
@Serializable
data class TextLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)
