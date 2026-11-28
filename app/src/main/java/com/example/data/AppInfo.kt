package com.example.data

import androidx.compose.ui.graphics.ImageBitmap

data class AppInfo(
    val packageName: String,
    val appName: String,
    val icon: ImageBitmap?,
    val isSystemApp: Boolean = false,
    val isBlocked: Boolean = false
)
