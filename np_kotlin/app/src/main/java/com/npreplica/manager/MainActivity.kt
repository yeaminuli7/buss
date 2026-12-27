package com.npreplica.manager

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.npreplica.manager.ui.DualPaneFileManager
import com.npreplica.manager.ui.theme.NPReplicaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NPReplicaTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    DualPaneFileManager()
                }
            }
        }
    }
}
