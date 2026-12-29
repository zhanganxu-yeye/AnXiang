package com.team.anxiang

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import com.team.anxiang.ui.editor.EditorModel
import com.team.anxiang.ui.screens.ImageWorkspace
import com.team.anxiang.ui.theme.AnXiangTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val editor = ViewModelProvider(this)[EditorModel::class.java]
        setContent { AnXiangTheme { ImageWorkspace(editor) } }
    }
}
