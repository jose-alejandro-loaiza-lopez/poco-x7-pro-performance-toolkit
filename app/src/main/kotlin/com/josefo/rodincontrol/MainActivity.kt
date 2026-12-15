package com.josefo.rodincontrol

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.josefo.rodincontrol.app.RodinNavHost
import com.josefo.rodincontrol.core.designsystem.RodinTheme
import com.josefo.rodincontrol.core.model.AppSettings
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        val language = newBase.getSharedPreferences(AppSettings.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(AppSettings.KEY_LANGUAGE, AppSettings.LANGUAGE_SYSTEM)
            ?: AppSettings.LANGUAGE_SYSTEM
        val systemLocale = Resources.getSystem().configuration.locales[0]
        val locale = when (language) {
            AppSettings.LANGUAGE_ENGLISH -> Locale.ENGLISH
            AppSettings.LANGUAGE_SPANISH -> Locale.forLanguageTag("es")
            else -> systemLocale
        }
        Locale.setDefault(locale)
        val base = if (language == AppSettings.LANGUAGE_SYSTEM) {
            newBase
        } else {
            val configuration = Configuration(newBase.resources.configuration)
            configuration.setLocale(locale)
            newBase.createConfigurationContext(configuration)
        }
        super.attachBaseContext(base)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        val container = (application as RodinApp).container
        setContent {
            RodinTheme {
                RodinNavHost(container = container)
            }
        }
    }
}
