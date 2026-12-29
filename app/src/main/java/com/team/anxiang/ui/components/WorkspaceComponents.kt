package com.team.anxiang.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.team.anxiang.R

internal val Mist = Color(0xfff8f9fd)
internal val Ink = Color(0xff202124)
internal val Muted = Color(0xff626878)
internal val Blue = Color(0xff2467c8)

@Composable
internal fun Glyph(id: Int, hint: String? = null, tint: Color = Ink, size: Dp = 24.dp) {
    Icon(painterResource(id), hint, Modifier.size(size), tint)
}

@Composable
internal fun Action(label: String, enabled: Boolean = true, click: () -> Unit) {
    Button(click, Modifier.fillMaxWidth().heightIn(min = 54.dp), enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Color.White)) {
        Text(label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun Header(title: String, back: () -> Unit, end: @Composable () -> Unit = {}) {
    Box(Modifier.fillMaxWidth().height(58.dp)) {
        IconButton(back, Modifier.align(Alignment.CenterStart)) { Glyph(R.drawable.ax_back, "返回") }
        Text(title, Modifier.align(Alignment.Center), color = Ink, fontWeight = FontWeight.Bold, fontSize = 19.sp)
        Box(Modifier.align(Alignment.CenterEnd)) { end() }
    }
}
