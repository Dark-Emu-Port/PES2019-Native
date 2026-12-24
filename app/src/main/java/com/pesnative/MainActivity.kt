package com.pesnative

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.graphics.Color
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.*

class MainActivity : Activity() {

    private val prefs by lazy {
        getSharedPreferences("pes_settings", MODE_PRIVATE)
    }

    private val backgroundColor = Color.rgb(15, 20, 32)
    private val accentColor = Color.rgb(38, 104, 230)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showHome()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun newPage(): LinearLayout {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(backgroundColor)
            setPadding(dp(24), dp(16), dp(24), dp(16))
            gravity = Gravity.CENTER_VERTICAL
        }

        val scroll = ScrollView(this).apply {
            setBackgroundColor(backgroundColor)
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
        val btn = Button(this).apply {
            this.text = text
            isAllCaps = false
            setTextColor(Color.WHITE)
            backgroundTintList =
                ColorStateList.valueOf(accentColor)
            setOnClickListener { action() }
        }

        page.addView(btn)
    }

    private fun showHome() {
        val page = newPage()

        heading(page, "PES 2019 Native", 32f)
        heading(page, "Launcher Android • v0.1.0", 16f)

        button(page, "Iniciar jogo") {
            AlertDialog.Builder(this)
                .setTitle("Runtime indisponível")
                .setMessage(
                    "O motor de execução do jogo ainda não foi integrado."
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

        val spinner = Spinner(this).apply {
            setPopupBackgroundDrawable(
                android.graphics.drawable.ColorDrawable(
                    Color.WHITE
                )
            )
        }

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
            prefs.getInt(key, defaultIndex)
                .coerceIn(options.indices)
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
                    prefs.edit()
                        .putInt(key, position)
                        .apply()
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
            page,
            "Resolução",
            "resolution",
            listOf("720p", "900p", "1080p"),
            0
        )

        choice(
            page,
            "Qualidade gráfica",
            "quality",
            listOf("Baixa", "Média", "Alta"),
            1
        )

        choice(
            page,
            "Limite de FPS",
            "fps",
            listOf("30 FPS", "45 FPS", "60 FPS"),
            0
        )

        button(page, "Voltar") {
            showHome()
        }
    }

    private fun showControls() {
        val page = newPage()

        heading(page, "Controles")

        choice(
            page,
            "Modo de controle",
            "control_mode",
            listOf("Virtual", "Gamepad", "Automático"),
            2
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
                        prefs.edit()
                            .putInt("opacity", progress)
                            .apply()
                    }
                }

                override fun onStartTrackingTouch(
                    seekBar: SeekBar?
                ) {}

                override fun onStopTrackingTouch(
                    seekBar: SeekBar?
                ) {}
            }
        )

        button(page, "Voltar") {
            showHome()
        }
    }
}
