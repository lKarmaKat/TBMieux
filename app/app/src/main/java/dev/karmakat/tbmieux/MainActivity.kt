package dev.karmakat.tbmieux

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.karmakat.tbmieux.ui.navigation.TbmNavHost
import dev.karmakat.tbmieux.ui.theme.TBMieuxTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as TbmieuxApplication).container
        setContent {
            TBMieuxTheme {
                TbmNavHost(container)
            }
        }
    }
}
