package com.pesnative

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*

class MainActivity : Activity() {

    private val prefs by lazy {
        getSharedPreferences("pes_settings", MODE_PRIVATE)
    }

    private val bgColor = Color.rgb(15, 20, 32)
    private val accentColor = Color.rgb(38, 104, 230)
    private val folderKey = "game_folder_uri"
    private val folderRequest = 1001

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (hasFolderAccess()) {
            showHome()
        } else {
            showFolderSetup()
        }
    }

    private fun hasFolderAccess(): Boolean {
        val saved = prefs.getString(folderKey, null)
            ?: return false

        val uri = Uri.parse(saved)

        return contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission
        }
    }

    private fun selectFolder() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
        }

        try {
            startActivityForResult(intent, folderRequest)
        } catch (e: Exception) {
            Toast.makeText(
                this,
                "Não foi possível abrir o seletor de pastas.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    @Deprecated("Deprecated in Android")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode != folderRequest ||
            resultCode != RESULT_OK
        ) return

        val uri = data?.data ?: return

        try {
            val flags = data.flags and
                Intent.FLAG_GRANT_READ_URI_PERMISSION

            contentResolver.takePersistableUriPermission(uri, flags)

            prefs.edit()
                .putString(folderKey, uri.toString())
                .apply()

            showHome()
        } catch (e: SecurityException) {
            Toast.makeText(
                this,
                "Não foi possível salvar a permissão da pasta.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun newPage(): LinearLayout {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
            setPadding(dp(24), dp(16), dp(24), dp(16))
            gravity = Gravity.CENTER_VERTICAL
        }

        val scroll = ScrollView(this).apply {
            setBackgroundColor(bgColor)
            isFillViewport = true
        }

        scroll.addView(page)
        setContentView(scroll)
        return page
    }

    private fun heading(
        page: LinearLayout,
        text: String,
        size: Float = 26f
    ) {
        page.addView(TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(Color.WHITE)
            setPadding(0, dp(8), 0, dp(12))
        })
    }

    private fun button(
        page: LinearLayout,
        text: String,
        action: () -> Unit
    ) {
        page.addView(Button(this).apply {
            this.text = text
            isAllCaps = false
            setTextColor(Color.WHITE)
            backgroundTintList = ColorStateList.valueOf(accentColor)
            setOnClickListener { action() }
        })
    }

    private fun showFolderSetup() {
        val page = newPage()
        heading(page, "PES 2019 Native", 32f)
        heading(page, "Configuração inicial", 20f)
        heading(
            page,
            "Selecione a pasta que contém os arquivos do PES 2019 para PC.",
            16f
        )

        button(page, "Selecionar pasta do jogo") {
            selectFolder()
        }

        button(page, "Sair") {
            finish()
        }
    }

    private fun showHome() {
        val page = newPage()
        heading(page, "PES 2019 Native", 32f)
        heading(page, "Launcher Android • v0.2.0", 16f)
        heading(page, "Pasta do jogo vinculada", 16f)

        button(page, "Iniciar jogo") {
            AlertDialog.Builder(this)
                .setTitle("Runtime indisponível")
                .setMessage(
                    "A pasta está vinculada, mas o motor de execução " +
                    "do jogo ainda não foi integrado."
                )
                .setPositiveButton("OK", null)
                .show()
        }

        button(page, "Gráficos e desempenho") {
            showGraphics()
        }

        button(page, "Controles") {
            showControls()
        }

        button(page, "Alterar pasta do jogo") {
            selectFolder()
        }

        button(page, "Sair") {
            finish()
        }
    }

    private fun choice(
        page: LinearLayout,
        label: String,
        key: String,
        options: List<String>,
        defaultIndex: Int
    ) {
        heading(page, label, 16f)

        val spinner = Spinner(this)
        val adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            options
        )
        adapter.setDropDownViewResource(
            android.R.layout.simple_spinner_dropdown_item
        )
        spinner.adapter = adapter
        spinner.setSelection(
            prefs.getInt(key, defaultIndex).coerceIn(options.indices)
        )
        page.addView(spinner)

        spinner.onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: AdapterView<*>?,
                    view: View?,
                    position: Int,
                    id: Long
                ) {
                    prefs.edit().putInt(key, position).apply()
                }

                override fun onNothingSelected(
                    parent: AdapterView<*>?
                ) {}
            }
    }

    private fun showGraphics() {
        val page = newPage()
        heading(page, "Gráficos e desempenho")

        choice(
            page, "Resolução", "resolution",
            listOf("720p", "900p", "1080p"), 0
        )
        choice(
            page, "Qualidade gráfica", "quality",
            listOf("Baixa", "Média", "Alta"), 1
        )
        choice(
            page, "Limite de FPS", "fps",
            listOf("30 FPS", "45 FPS", "60 FPS"), 0
        )

        button(page, "Voltar") { showHome() }
    }

    private fun showControls() {
        val page = newPage()
        heading(page, "Controles")

        choice(
            page, "Modo de controle", "control_mode",
            listOf("Virtual", "Gamepad", "Automático"), 2
        )

        heading(page, "Opacidade dos botões virtuais", 16f)

        val opacity = SeekBar(this).apply {
            max = 100
            progress = prefs.getInt("opacity", 70)
        }
        page.addView(opacity)

        opacity.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    seekBar: SeekBar?,
                    progress: Int,
                    fromUser: Boolean
                ) {
                    if (fromUser) {
                        prefs.edit().putInt("opacity", progress).apply()
                    }
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            }
        )

        button(page, "Voltar") { showHome() }
    }
}
