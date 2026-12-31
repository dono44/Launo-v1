package com.darko44.launo

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {
    private val permissions = mutableListOf(
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.READ_CALENDAR,
        Manifest.permission.WRITE_CALENDAR,
        Manifest.permission.CALL_PHONE,
        Manifest.permission.READ_PHONE_STATE
    ).apply {
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val granted = result.filterValues { it }.keys
            statusText?.text = "Autorisations accordées : ${granted.size}/${result.size}.\nLes SMS et certaines fonctions téléphoniques nécessitent une activation dédiée dans Android."
        }

    private var statusText: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 48)
            setBackgroundColor(android.graphics.Color.rgb(9, 13, 22))
        }
        val title = TextView(this).apply {
            text = "LAUNO"
            textSize = 34f
            setTextColor(android.graphics.Color.WHITE)
        }
        val subtitle = TextView(this).apply {
            text = "Ton assistante personnelle locale"
            textSize = 16f
            setTextColor(android.graphics.Color.LTGRAY)
            setPadding(0, 8, 0, 32)
        }
        statusText = TextView(this).apply {
            text = "Bienvenue. Configure les autorisations du téléphone pour commencer."
            textSize = 14f
            setTextColor(android.graphics.Color.WHITE)
        }
        val grant = Button(this).apply {
            text = "Configurer les autorisations"
            setOnClickListener {
                val missing = permissions.filter {
                    ContextCompat.checkSelfPermission(this@MainActivity, it) != PackageManager.PERMISSION_GRANTED
                }
                if (missing.isEmpty()) {
                    statusText?.text = "Les autorisations demandées sont déjà accordées."
                } else {
                    permissionLauncher.launch(missing.toTypedArray())
                }
            }
        }
        val disclaimer = TextView(this).apply {
            text = "\nVersion initiale de développement. Le moteur IA local, la reconnaissance vocale, la lecture et l'envoi SMS, les appels et l'agenda seront intégrés et testés dans les prochaines étapes. Aucune communication n'est envoyée automatiquement par cette base."
            textSize = 12f
            setTextColor(android.graphics.Color.LTGRAY)
        }

        root.addView(title)
        root.addView(subtitle)
        root.addView(statusText)
        root.addView(grant)
        root.addView(disclaimer)
        setContentView(root)
    }
}
