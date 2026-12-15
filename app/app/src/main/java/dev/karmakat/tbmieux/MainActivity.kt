package dev.karmakat.tbmieux

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.karmakat.tbmieux.ui.navigation.AppTarget
import dev.karmakat.tbmieux.ui.navigation.TbmNavHost
import dev.karmakat.tbmieux.ui.theme.TBMieuxTheme

class MainActivity : ComponentActivity() {

    /** Destination demandée par un lancement externe (clic sur un widget), consommée une fois par le graphe de navigation. */
    private var target by mutableStateOf<AppTarget?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Pas après une recréation (rotation) : la destination a déjà été ouverte et la pile est restaurée.
        if (savedInstanceState == null) target = AppTarget.from(intent)
        val container = (application as TbmieuxApplication).container
        setContent {
            TBMieuxTheme {
                TbmNavHost(container, target = target, onTargetHandled = { target = null })
            }
        }
    }

    /** Clic sur un widget alors que l'application est déjà ouverte (`singleTop`). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        AppTarget.from(intent)?.let { target = it }
    }
}
