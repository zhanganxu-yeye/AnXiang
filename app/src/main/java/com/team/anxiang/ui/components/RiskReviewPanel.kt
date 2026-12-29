package com.team.anxiang.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun RiskReviewPanel(summary: String, details: List<String> = emptyList()) {
    Surface(Modifier.fillMaxWidth(), color = androidx.compose.ui.graphics.Color(0xffeef0f6)) {
        Column(Modifier.padding(10.dp)) {
            Text(summary, color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            details.forEach { Text(it, color = Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
}
