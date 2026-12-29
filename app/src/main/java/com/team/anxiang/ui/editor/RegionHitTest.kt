package com.team.anxiang.ui.editor

import androidx.compose.ui.geometry.Offset
import com.team.anxiang.data.model.ImageRegion

internal fun ImageRegion.contains(point: Offset): Boolean =
    point.x >= left && point.x < right && point.y >= top && point.y < bottom
