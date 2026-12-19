package com.patreze.rgbplaygestao

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.Stack
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private class ReferenciaCliente(
    var apiId: Long?,
    var nome: String
)

class MainActivity : Activity() {

    private val preferencias by lazy {
        ClienteStorage.prefs(this)
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val CODIGO_SELECIONAR_BACKUP = 1001
    private val CODIGO_PERMISSAO_NOTIFICACAO = 1002

    private val pilhaTelas = Stack<() -> Unit>()
    private var navegandoVoltar = false
    private var callbackVoltarModerno: OnBackInvokedCallback? = null
    private var callbackVoltarRegistrado = false

    // Cores Dark
    private val fundoCard = Color.rgb(20, 20, 22)
    private val fundoCampo = Color.rgb(18, 18, 20)
    private val branco = Color.rgb(255, 255, 255)
    private val cinza = Color.rgb(160, 160, 160)
    private val cinzaBorda = Color.rgb(55, 55, 60)
    private val verde = Color.rgb(0, 230, 118)
    private val vermelho = Color.rgb(244, 67, 54)
    private val azul = Color.rgb(41, 121, 255)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        configurarCallbackVoltarModerno()
        solicitarPermissaoNotificacao()
        agendarNotificacoesVencimento()

        mostrarInicio()
    }

    override fun onDestroy() {
        desregistrarCallbackVoltarModerno()
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun configurarCallbackVoltarModerno() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            callbackVoltarModerno = OnBackInvokedCallback {
                voltarTela()
            }
        }
    }

    private fun atualizarCallbackVoltarModerno() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val callback = callbackVoltarModerno ?: return
            val deveRegistrar = pilhaTelas.size > 1
            if (deveRegistrar && !callbackVoltarRegistrado) {
                onBackInvokedDispatcher.registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    callback
                )
                callbackVoltarRegistrado = true
            } else if (!deveRegistrar && callbackVoltarRegistrado) {
                onBackInvokedDispatcher.unregisterOnBackInvokedCallback(callback)
                callbackVoltarRegistrado = false
            }
        }
    }

    private fun desregistrarCallbackVoltarModerno() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && callbackVoltarRegistrado) {
            val callback = callbackVoltarModerno
            if (callback != null) {
                try {
                    onBackInvokedDispatcher.unregisterOnBackInvokedCallback(callback)
                } catch (_: Exception) {
                }
            }
            callbackVoltarRegistrado = false
        }
    }

    private fun navegarPara(acao: () -> Unit) {
        if (!navegandoVoltar) {
            pilhaTelas.push(acao)
        }
        navegandoVoltar = false
        atualizarCallbackVoltarModerno()
        acao()
    }

    private fun voltarTela() {
        if (pilhaTelas.size > 1) {
            pilhaTelas.pop()
            val telaAnterior = pilhaTelas.peek()
            navegandoVoltar = true
            atualizarCallbackVoltarModerno()
            telaAnterior.invoke()
            navegandoVoltar = false
        } else {
            finish()
        }
    }

    @Deprecated("Compatibilidade com Android 12 e anteriores")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (pilhaTelas.size > 1) {
            voltarTela()
        } else {
            super.onBackPressed()
        }
    }

    private fun atividadeAtiva(): Boolean = !isFinishing && !isDestroyed

    private fun solicitarPermissaoNotificacao() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    CODIGO_PERMISSAO_NOTIFICACAO
                )
            }
        }
    }

    private fun agendarNotificacoesVencimento() {
        try {
            val requisicaoTrabalho = PeriodicWorkRequestBuilder<VencimentoWorker>(
                24, TimeUnit.HOURS
            ).build()

            WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
                "VerificacaoVencimentos",
                ExistingPeriodicWorkPolicy.KEEP,
                requisicaoTrabalho
            )
        } catch (_: Exception) {
        }
    }

    private fun carregarClientes(): MutableList<Cliente> = ClienteStorage.carregarClientes(this)

    private fun salvarClientes(clientes: List<Cliente>) = ClienteStorage.salvarClientes(this, clientes)

    private fun obterVencimentoPendente(cliente: Cliente): Calendar? =
        VencimentoUtils.obterVencimentoPendente(cliente)

    private fun obterStatus(dias: Long): StatusVencimento = VencimentoUtils.obterStatus(dias)

    private fun diasAte(calendario: Calendar): Long = VencimentoUtils.diasAte(calendario)

    private fun formatarData(calendario: Calendar): String = VencimentoUtils.formatarData(calendario)

    private fun formatarDiaMes(calendario: Calendar): String = VencimentoUtils.formatarDiaMes(calendario)

    private fun formatarNomeMes(chaveAnoMes: String): String = VencimentoUtils.formatarNomeMes(chaveAnoMes)

    private fun obterFundoComTextura(): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.rgb(20, 20, 24),
                Color.rgb(10, 10, 12),
                Color.rgb(5, 5, 6)
            )
        )
    }

    private fun criarBase(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = obterFundoComTextura()
            setPadding(dp(20), dp(16), dp(20), dp(16))
        }
    }

    private fun criarAreaCentral(conteudo: LinearLayout): ScrollView {
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            background = obterFundoComTextura()
        }
        scroll.addView(
            conteudo,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        return scroll
    }

    private fun adicionarNaTela(tela: LinearLayout, scroll: ScrollView) {
        tela.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )
        setContentView(tela)
    }

    private fun titulo(texto: String, tamanho: Float = 22f): TextView {
        return TextView(this).apply {
            text = texto
            textSize = tamanho
            setTextColor(branco)
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setPadding(8, dp(6), 8, dp(14))
        }
    }

    private fun texto(texto: String, tamanho: Float = 15f): TextView {
        return TextView(this).apply {
            text = texto
            textSize = tamanho
            setTextColor(branco)
            gravity = Gravity.CENTER
            setPadding(8, 8, 8, 8)
        }
    }

    private fun botao(
        texto: String,
        corBorda: Int,
        altura: Int = 62,
        tamanhoFonte: Float = 15f,
        acao: () -> Unit
    ): TextView {
        return TextView(this).apply {
            this.text = texto
            textSize = tamanhoFonte
            setTextColor(branco)
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 2
            setPadding(18, 8, 18, 8)
            background = GradientDrawable().apply {
                setColor(Color.rgb(16, 16, 18))
                setStroke(dp(2), corBorda)
                cornerRadius = dp(16).toFloat()
            }
            isClickable = true
            setOnClickListener { acao() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(altura)
            ).apply {
                topMargin = dp(6)
                bottomMargin = dp(6)
            }
        }
    }

    private fun espaco(altura: Int): Space {
        return Space(this).apply {
            layoutParams = LinearLayout.LayoutParams(1, dp(altura))
        }
    }

    private fun dp(valor: Int): Int {
        val densidade = resources.displayMetrics.density
        return (valor * densidade).toInt()
    }

    private fun criarLogo(): LinearLayout {
        val caixa = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(10, dp(6), 10, dp(16))
        }

        val logo = ImageView(this).apply {
            setImageResource(R.drawable.logo_rgb)
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
        }

        caixa.addView(
            logo,
            LinearLayout.LayoutParams(
                dp(210),
                dp(160)
            )
        )

        val subtitulo = TextView(this).apply {
            text = "GESTÃO DE CLIENTES"
            textSize = 12f
            setTextColor(cinza)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, 0)
        }

        caixa.addView(subtitulo)
        return caixa
    }

    private fun mostrarInicio() {
        pilhaTelas.clear()
        pilhaTelas.push { mostrarInicio() }
        atualizarCallbackVoltarModerno()

        val tela = criarBase()
        val conteudo = criarBase().apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        conteudo.addView(criarLogo())
        conteudo.addView(espaco(6))

        conteudo.addView(
            botao("ADICIONAR CLIENTE", vermelho, 62, 15f) {
                navegarPara { mostrarAdicionarCliente() }
            }
        )

        conteudo.addView(
            botao("VER CLIENTES", verde, 62, 15f) {
                navegarPara { mostrarClientes() }
            }
        )

        conteudo.addView(
            botao("PRÓXIMOS VENCIMENTOS", azul, 62, 15f) {
                navegarPara { mostrarProximosVencimentos() }
            }
        )

        conteudo.addView(espaco(8))

        val tokenConfigurado = ClienteStorage.obterToken(this).isNotEmpty()
        val containerApi = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val btnSync = TextView(this).apply {
            text = "SINCRONIZAR PAINEL"
            textSize = 12f
            setTextColor(branco)
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setPadding(8, dp(12), 8, dp(12))
            background = GradientDrawable().apply {
                setColor(Color.rgb(18, 18, 20))
                setStroke(dp(1), azul)
                cornerRadius = dp(14).toFloat()
            }
            setOnClickListener {
                sincronizarComPainel { mostrarInicio() }
            }
        }
        containerApi.addView(
            btnSync,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(6)
            }
        )

        val btnConfigApi = TextView(this).apply {
            text = if (tokenConfigurado) "API: CONFIGURADA" else "CONFIGURAR API"
            textSize = 12f
            setTextColor(if (tokenConfigurado) verde else branco)
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setPadding(8, dp(12), 8, dp(12))
            background = GradientDrawable().apply {
                setColor(Color.rgb(18, 18, 20))
                setStroke(dp(1), if (tokenConfigurado) verde else cinzaBorda)
                cornerRadius = dp(14).toFloat()
            }
            setOnClickListener { abrirConfiguracaoApi { mostrarInicio() } }
        }
        containerApi.addView(
            btnConfigApi,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = dp(6)
            }
        )

        conteudo.addView(containerApi)

        val ultimaSync = ClienteStorage.obterUltimaSincronizacao(this)
        if (ultimaSync > 0L) {
            val txtSync = TextView(this).apply {
                text = "Última sincronização: ${VencimentoUtils.formatarDataHora(ultimaSync)}"
                textSize = 11f
                setTextColor(cinza)
                gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, 0)
            }
            conteudo.addView(txtSync)
        }

        conteudo.addView(espaco(10))

        val containerBackup = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val btnExportar = TextView(this).apply {
            text = "EXPORTAR BACKUP"
            textSize = 12f
            setTextColor(branco)
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setPadding(8, dp(12), 8, dp(12))
            background = GradientDrawable().apply {
                setColor(Color.rgb(18, 18, 20))
                setStroke(2, cinzaBorda)
                cornerRadius = dp(14).toFloat()
            }
            setOnClickListener { exportarBackup() }
        }
        val paramsExportar = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            rightMargin = dp(6)
        }
        containerBackup.addView(btnExportar, paramsExportar)

        val btnImportar = TextView(this).apply {
            text = "RESTAURAR BACKUP"
            textSize = 12f
            setTextColor(branco)
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setPadding(8, dp(12), 8, dp(12))
            background = GradientDrawable().apply {
                setColor(Color.rgb(18, 18, 20))
                setStroke(2, cinzaBorda)
                cornerRadius = dp(14).toFloat()
            }
            setOnClickListener { abrirSeletorArquivoBackup() }
        }
        val paramsImportar = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            leftMargin = dp(6)
        }
        containerBackup.addView(btnImportar, paramsImportar)

        conteudo.addView(containerBackup)

        val scroll = criarAreaCentral(conteudo)
        adicionarNaTela(tela, scroll)
    }

    private fun criarDialogProgresso(mensagem: String): AlertDialog {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(18))
            setBackgroundColor(fundoCard)
        }
        val spinner = ProgressBar(this).apply {
            isIndeterminate = true
        }
        val txt = TextView(this).apply {
            text = mensagem
            textSize = 14f
            setTextColor(branco)
            setPadding(dp(16), 0, 0, 0)
        }
        layout.addView(spinner)
        layout.addView(txt)
        return AlertDialog.Builder(this)
            .setView(layout)
            .setCancelable(false)
            .create()
    }

    private fun abrirConfiguracaoApi(aoSalvar: (() -> Unit)? = null) {
        val tokenAtual = ClienteStorage.obterToken(this)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(10))
            setBackgroundColor(fundoCard)
        }

        val infoUrl = TextView(this).apply {
            text = "Servidor: ${WarezApiClient.BASE_URL}\n\n" +
                "Cole o Bearer Token ou API Key (wz_...) do painel Warez. " +
                "O token é armazenado apenas localmente neste aparelho."
            textSize = 13f
            setTextColor(cinza)
            setPadding(0, 0, 0, dp(12))
        }
        container.addView(infoUrl)

        val campoToken = EditText(this).apply {
            hint = "Cole seu token Bearer aqui"
            setHintTextColor(ColorStateList.valueOf(Color.rgb(120, 120, 125)))
            setTextColor(branco)
            textSize = 14f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(tokenAtual)
            setSelection(tokenAtual.length)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(fundoCampo)
                setStroke(1, cinzaBorda)
                cornerRadius = dp(12).toFloat()
            }
        }
        container.addView(
            campoToken,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val chkMostrar = CheckBox(this).apply {
            text = "Mostrar token"
            setTextColor(cinza)
            setPadding(0, dp(8), 0, 0)
            setOnCheckedChangeListener { _, checked ->
                val cursor = campoToken.selectionEnd
                campoToken.inputType = if (checked) {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                } else {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
                campoToken.setSelection(cursor.coerceIn(0, campoToken.text.length))
            }
        }
        container.addView(chkMostrar)

        val builder = AlertDialog.Builder(this)
            .setTitle("Configurar API Warez")
            .setView(container)
            .setPositiveButton("SALVAR") { _, _ ->
                val digitado = ClienteStorage.sanitizarToken(campoToken.text.toString())
                if (digitado.isEmpty()) {
                    Toast.makeText(this, "Informe um token válido.", Toast.LENGTH_SHORT).show()
                } else {
                    ClienteStorage.salvarToken(this, digitado)
                    Toast.makeText(this, "Token salvo com sucesso!", Toast.LENGTH_SHORT).show()
                    aoSalvar?.invoke()
                }
            }
            .setNegativeButton("CANCELAR", null)

        if (tokenAtual.isNotEmpty()) {
            builder.setNeutralButton("LIMPAR TOKEN") { _, _ ->
                ClienteStorage.limparToken(this)
                Toast.makeText(this, "Token removido.", Toast.LENGTH_SHORT).show()
                aoSalvar?.invoke()
            }
        }

        builder.show()
    }

    private fun sincronizarComPainel(aoConcluir: () -> Unit) {
        val token = ClienteStorage.obterToken(this)
        if (token.isEmpty()) {
            Toast.makeText(this, "Configure o token Bearer da API primeiro.", Toast.LENGTH_LONG).show()
            abrirConfiguracaoApi { sincronizarComPainel(aoConcluir) }
            return
        }

        val dialogo = criarDialogProgresso("Sincronizando clientes com o painel Warez...")
        dialogo.show()

        executor.execute {
            val resultado = WarezApiClient.buscarClientesAtivos(token)
            runOnUiThread {
                if (!atividadeAtiva()) return@runOnUiThread
                try {
                    dialogo.dismiss()
                } catch (_: Exception) {
                }

                when (resultado) {
                    is ApiResult.Success -> {
                        val resumo = ClienteStorage.mesclarClientesApi(this, resultado.data)
                        val msg = "Sincronizado! ${resumo.totalApi} da API " +
                            "(${resumo.adicionados} novo(s), ${resumo.atualizados} atualizado(s))."
                        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                        aoConcluir()
                    }
                    is ApiResult.Error -> {
                        AlertDialog.Builder(this)
                            .setTitle("Erro na sincronização")
                            .setMessage(resultado.message)
                            .setPositiveButton("OK", null)
                            .show()
                    }
                }
            }
        }
    }

    private fun exportarBackup() {
        val textoClientes = preferencias.getString("clientes", "[]") ?: "[]"
        if (textoClientes == "[]") {
            Toast.makeText(this, "Nenhum cliente cadastrado para backup.", Toast.LENGTH_SHORT).show()
            return
        }

        Executors.newSingleThreadExecutor().execute {
            try {
                val nomeArquivo = "backup_rgb_play_" +
                    SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date()) + ".json"
                val bytes = textoClientes.toByteArray(Charsets.UTF_8)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, nomeArquivo)
                        put(MediaStore.Downloads.MIME_TYPE, "application/json")
                        put(MediaStore.Downloads.RELATIVE_PATH, "Download")
                    }

                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw Exception("Erro ao criar arquivo.")

                    contentResolver.openOutputStream(uri).use { saida ->
                        saida?.write(bytes)
                    }

                    runOnUiThread {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        startActivity(Intent.createChooser(intent, "Salvar backup / Enviar"))
                    }
                } else {
                    runOnUiThread {
                        Toast.makeText(this, "Requer Android 10 ou superior.", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Erro no backup: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun abrirSeletorArquivoBackup() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intent, CODIGO_SELECIONAR_BACKUP)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == CODIGO_SELECIONAR_BACKUP && resultCode == RESULT_OK) {
            data?.data?.let { uri ->
                restaurarBackup(uri)
            }
        }
    }

    private fun restaurarBackup(uri: Uri) {
        try {
            val conteudo = contentResolver.openInputStream(uri)?.bufferedReader().use { it?.readText() } ?: ""
            val jsonArray = JSONArray(conteudo)
            if (jsonArray.length() > 0) {
                preferencias.edit().putString(ClienteStorage.KEY_CLIENTES, conteudo).apply()
                val clientesCarregados = carregarClientes()
                salvarClientes(clientesCarregados)
                Toast.makeText(this, "${clientesCarregados.size} clientes restaurados com sucesso!", Toast.LENGTH_LONG).show()
                mostrarInicio()
            } else {
                Toast.makeText(this, "Arquivo vazio ou inválido.", Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Falha ao ler arquivo de backup JSON.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun campo(dica: String, tipo: Int = InputType.TYPE_CLASS_TEXT): EditText {
        return EditText(this).apply {
            hint = dica
            setHintTextColor(ColorStateList.valueOf(Color.rgb(120, 120, 125)))
            setTextColor(branco)
            textSize = 15f
            inputType = tipo
            setSingleLine(true)
            setPadding(dp(16), 0, dp(16), 0)
            background = GradientDrawable().apply {
                setColor(fundoCampo)
                setStroke(1, cinzaBorda)
                cornerRadius = dp(14).toFloat()
            }
        }
    }

    private fun aplicarMascaraTelefone(campo: EditText) {
        var alterando = false
        campo.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (alterando) return
                val numeros = s?.toString()?.filter { it.isDigit() } ?: ""
                val limitado = numeros.take(11)
                val formatado = formatarTelefone(limitado)
                if (s?.toString() != formatado) {
                    alterando = true
                    campo.setText(formatado)
                    campo.setSelection(formatado.length)
                    alterando = false
                }
            }
        })
    }

    private fun formatarTelefone(numeros: String): String {
        if (numeros.isEmpty()) return ""
        if (numeros.length <= 2) return "($numeros"
        if (numeros.length <= 7) return "(" + numeros.substring(0, 2) + ") " + numeros.substring(2)
        if (numeros.length <= 11) {
            val ddd = numeros.substring(0, 2)
            val restante = numeros.substring(2)
            return if (restante.length <= 5) {
                "($ddd) $restante"
            } else {
                "(" + ddd + ") " + restante.substring(0, 5) + "-" + restante.substring(5)
            }
        }
        return numeros
    }

    private fun mostrarAdicionarCliente(
        clienteExistente: Cliente? = null,
        referenciaVoltar: ReferenciaCliente? = null
    ) {
        val editando = clienteExistente != null
        val tela = criarBase()
        val conteudo = criarBase().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), dp(10), dp(4), dp(10))
        }

        conteudo.addView(titulo(if (editando) "EDITAR CLIENTE" else "ADICIONAR CLIENTE", 22f))

        val nome = campo("Nome do cliente")
        val contato = campo("WhatsApp / telefone", InputType.TYPE_CLASS_PHONE)
        aplicarMascaraTelefone(contato)

        val dia = campo("Dia da contratação (1 a 31)", InputType.TYPE_CLASS_NUMBER).apply {
            filters = arrayOf(InputFilter.LengthFilter(2))
        }

        if (clienteExistente != null) {
            nome.setText(clienteExistente.nome)
            contato.setText(clienteExistente.contato)
            if (clienteExistente.dia in 1..31) {
                dia.setText(clienteExistente.dia.toString())
            }
        }

        val paramsCampo = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(54)
        ).apply {
            topMargin = dp(6)
            bottomMargin = dp(6)
        }

        conteudo.addView(nome, paramsCampo)
        conteudo.addView(contato, paramsCampo)
        conteudo.addView(dia, paramsCampo)

        conteudo.addView(espaco(10))

        conteudo.addView(
            botao(
                if (editando) "SALVAR ALTERAÇÕES" else "CADASTRAR CLIENTE",
                if (editando) azul else verde,
                62,
                15f
            ) {
                val nomeTexto = nome.text.toString().trim()
                val contatoTexto = contato.text.toString().trim()
                val diaTexto = dia.text.toString().trim()

                if (nomeTexto.isEmpty()) {
                    Toast.makeText(this, "Informe o nome do cliente.", Toast.LENGTH_SHORT).show()
                    return@botao
                }

                val diaNumero = diaTexto.toIntOrNull()
                if (diaNumero == null || diaNumero !in 1..31) {
                    Toast.makeText(this, "Informe um dia entre 1 e 31.", Toast.LENGTH_SHORT).show()
                    return@botao
                }

                val clientes = carregarClientes()

                if (!editando) {
                    if (clientes.any { it.nome.equals(nomeTexto, ignoreCase = true) }) {
                        Toast.makeText(this, "Esse cliente já está cadastrado.", Toast.LENGTH_SHORT).show()
                        return@botao
                    }

                    // No cadastro novo hoje, o mês atual já conta como pago (adesão inicial)
                    val mesAtualQuitado = VencimentoUtils.mesAtualChave()
                    clientes.add(Cliente(nomeTexto, contatoTexto, diaNumero, ultimoMesPago = mesAtualQuitado))
                } else {
                    val alvo = clienteExistente!!
                    val cliente = clientes.find {
                        (alvo.apiId != null && it.apiId == alvo.apiId) ||
                            it.nome.equals(alvo.nome, ignoreCase = true)
                    }
                    if (cliente != null) {
                        cliente.nome = nomeTexto
                        cliente.contato = contatoTexto
                        cliente.dia = diaNumero
                        referenciaVoltar?.nome = nomeTexto
                        referenciaVoltar?.apiId = cliente.apiId
                    }
                }

                salvarClientes(clientes)
                Toast.makeText(this, if (editando) "Cliente atualizado." else "Cliente cadastrado com sucesso!", Toast.LENGTH_SHORT).show()
                voltarTela()
            }
        )

        conteudo.addView(
            botao("VOLTAR", cinzaBorda, 56, 14f) {
                voltarTela()
            }
        )

        adicionarNaTela(tela, criarAreaCentral(conteudo))
    }

    private fun mostrarClientes() {
        val tela = criarBase()
        val conteudo = criarBase().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }

        conteudo.addView(titulo("CLIENTES", 22f))

        val todosClientes = carregarClientes()
        todosClientes.sortBy { obterVencimentoPendente(it)?.timeInMillis ?: Long.MAX_VALUE }

        conteudo.addView(
            botao("SINCRONIZAR PAINEL", azul, 48, 13f) {
                sincronizarComPainel { mostrarClientes() }
            }
        )

        val campoBusca = campo("Pesquisar por nome, usuário ou contato...").apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48)
            ).apply {
                topMargin = dp(4)
                bottomMargin = dp(14)
            }
        }
        conteudo.addView(campoBusca)

        val containerLista = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        conteudo.addView(containerLista)

        fun renderizarLista(filtro: String) {
            containerLista.removeAllViews()

            val filtrados = if (filtro.isEmpty()) {
                todosClientes
            } else {
                todosClientes.filter {
                    it.nome.contains(filtro, ignoreCase = true) ||
                        it.username.contains(filtro, ignoreCase = true) ||
                        it.contato.contains(filtro)
                }
            }

            if (filtrados.isEmpty()) {
                containerLista.addView(texto(if (filtro.isEmpty()) "Nenhum cliente cadastrado." else "Nenhum cliente encontrado.", 15f))
                return
            }

            filtrados.forEach { cliente ->
                val pendente = obterVencimentoPendente(cliente)
                val dias = pendente?.let { diasAte(it) } ?: Long.MAX_VALUE
                val status = if (pendente != null) obterStatus(dias) else StatusVencimento.EM_DIA

                val ref = ReferenciaCliente(cliente.apiId, cliente.nome)
                val card = criarCardRetangular(cliente, pendente, dias, status) {
                    navegarPara { mostrarDetalhesClientePorReferencia(ref) }
                }

                containerLista.addView(
                    card,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        bottomMargin = dp(8)
                    }
                )
            }
        }

        renderizarLista("")

        campoBusca.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                renderizarLista(s?.toString()?.trim() ?: "")
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        conteudo.addView(espaco(10))
        conteudo.addView(
            botao("VOLTAR", cinzaBorda, 56, 14f) {
                voltarTela()
            }
        )

        adicionarNaTela(tela, criarAreaCentral(conteudo))
    }

    // Cores:
    // EM DIA -> Fundo preto com borda verde
    // PRÓXIMO -> Fundo preto com borda vermelha
    // VENCIDO -> Fundo totalmente vermelho sem borda, texto todo branco
    private fun criarCardRetangular(
        cliente: Cliente,
        vencimento: Calendar?,
        dias: Long,
        status: StatusVencimento,
        acao: () -> Unit
    ): LinearLayout {
        val ehVencido = status == StatusVencimento.VENCIDO

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply {
                if (ehVencido) {
                    setColor(vermelho)
                    setStroke(0, Color.TRANSPARENT)
                } else {
                    setColor(fundoCard)
                    val corBorda = if (status == StatusVencimento.PROXIMO) vermelho else verde
                    setStroke(dp(1), corBorda)
                }
                cornerRadius = dp(12).toFloat()
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { acao() }

            val colunaInfo = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val txtNome = TextView(context).apply {
                text = cliente.nome
                textSize = 15f
                setTextColor(branco)
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            colunaInfo.addView(txtNome)

            val partesSub = mutableListOf<String>()
            val apiId = cliente.apiId
            if (apiId != null) {
                partesSub.add("ID #$apiId")
            }
            if (cliente.dia in 1..31) {
                partesSub.add("Dia ${cliente.dia}")
            }
            if (cliente.statusApi == 0) {
                partesSub.add("Bloqueado")
            }
            val subTexto = if (partesSub.isEmpty()) "Sem vencimento" else partesSub.joinToString(" • ")

            val txtSub = TextView(context).apply {
                text = subTexto
                textSize = 12f
                setTextColor(if (ehVencido) Color.rgb(240, 240, 240) else cinza)
                setPadding(0, dp(2), 0, 0)
            }
            colunaInfo.addView(txtSub)

            addView(colunaInfo)

            val colunaData = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
            }

            val txtVenc = TextView(context).apply {
                text = if (vencimento != null) formatarDiaMes(vencimento) else "--/--"
                textSize = 16f
                setTextColor(branco)
                typeface = Typeface.DEFAULT_BOLD
            }
            colunaData.addView(txtVenc)

            val labelStatus = when {
                vencimento == null -> "Sem data"
                ehVencido -> "VENCIDO"
                dias == 0L -> "Hoje"
                dias == 1L -> "Amanhã"
                dias in 2L..3L -> "Em $dias d"
                else -> "Em dia"
            }

            val txtLabel = TextView(context).apply {
                text = labelStatus
                textSize = 11f
                setTextColor(if (ehVencido) branco else if (status == StatusVencimento.PROXIMO) vermelho else cinza)
                typeface = if (ehVencido || status == StatusVencimento.PROXIMO) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }
            colunaData.addView(txtLabel)

            addView(colunaData)
        }
    }

    private fun mostrarProximosVencimentos() {
        val tela = criarBase()
        val conteudo = criarBase().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }

        conteudo.addView(titulo("PRÓXIMOS VENCIMENTOS", 22f))

        val clientesCriticos = carregarClientes().mapNotNull { cli ->
            val pendente = obterVencimentoPendente(cli) ?: return@mapNotNull null
            val dias = diasAte(pendente)
            if (dias <= 3L) Triple(cli, pendente, dias) else null
        }.sortedBy { it.second.timeInMillis }

        if (clientesCriticos.isEmpty()) {
            conteudo.addView(
                texto("Nenhum cliente vencido ou\nvencendo nos próximos 3 dias.", 15f)
            )
        } else {
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }

            clientesCriticos.forEach { (cliente, pendente, dias) ->
                val status = obterStatus(dias)
                val ref = ReferenciaCliente(cliente.apiId, cliente.nome)

                val card = criarCardRetangular(cliente, pendente, dias, status) {
                    navegarPara { mostrarDetalhesClientePorReferencia(ref) }
                }

                container.addView(
                    card,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        bottomMargin = dp(8)
                    }
                )
            }

            conteudo.addView(container)
        }

        conteudo.addView(espaco(12))
        conteudo.addView(
            botao("VOLTAR", cinzaBorda, 56, 14f) {
                voltarTela()
            }
        )

        adicionarNaTela(tela, criarAreaCentral(conteudo))
    }

    private fun mostrarDetalhesClientePorReferencia(ref: ReferenciaCliente) {
        val clientes = carregarClientes()
        val encontrado = clientes.find {
            (ref.apiId != null && it.apiId == ref.apiId) ||
                it.nome.equals(ref.nome, ignoreCase = true)
        }
        if (encontrado == null) {
            Toast.makeText(this, "Cliente não encontrado.", Toast.LENGTH_SHORT).show()
            voltarTela()
            return
        }
        mostrarDetalhesCliente(encontrado, ref)
    }

    private fun mostrarDetalhesCliente(
        cliente: Cliente,
        referencia: ReferenciaCliente = ReferenciaCliente(cliente.apiId, cliente.nome)
    ) {
        val tela = criarBase()
        val conteudo = criarBase().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), dp(12), dp(4), dp(12))
        }

        conteudo.addView(titulo(cliente.nome, 22f))

        val apiId = cliente.apiId
        if (apiId != null) {
            val statusTextoApi = when (cliente.statusApi) {
                1 -> "Ativo"
                0 -> "Bloqueado"
                else -> "Desconhecido"
            }
            val infoPainel = buildString {
                append("Painel Warez • ID #$apiId")
                if (cliente.username.isNotEmpty()) append("\nUsuário: ${cliente.username}")
                append("\nStatus: $statusTextoApi")
                if (cliente.planName.isNotEmpty()) append("\nPlano: ${cliente.planName}")
                if (cliente.notes.isNotEmpty()) append("\nObs: ${cliente.notes}")
            }
            conteudo.addView(texto(infoPainel, 13f).apply { setTextColor(cinza) })
        }

        val vencimento = obterVencimentoPendente(cliente)
        val contatoExibicao = if (cliente.contato.isEmpty()) "Não informado" else cliente.contato

        val contato = TextView(this).apply {
            text = "WhatsApp\n$contatoExibicao"
            textSize = 15f
            setTextColor(if (cliente.contato.isEmpty()) cinza else verde)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            if (cliente.contato.isNotEmpty()) {
                isClickable = true
                setOnClickListener { abrirWhatsApp(cliente.contato) }
            }
        }
        conteudo.addView(contato)

        if (cliente.dia in 1..31) {
            conteudo.addView(texto("Dia do vencimento\nTodo dia ${cliente.dia}", 14f))
        }

        if (vencimento != null) {
            val dias = diasAte(vencimento)
            val ehVencido = dias < 0L
            val textoStatus = when {
                ehVencido -> "VENCIDO (${-dias} dias em atraso)"
                dias == 0L -> "VENCE HOJE"
                dias == 1L -> "VENCE AMANHÃ"
                else -> "Faltam $dias dias"
            }
            val origem = if (cliente.temExpDateValida()) "Vencimento (Painel Warez)" else "Vencimento pendente"
            conteudo.addView(texto("$origem\n${formatarData(vencimento)}\n$textoStatus", 15f))
        } else {
            conteudo.addView(texto("Vencimento não informado", 15f))
        }

        if (cliente.ultimoMesPago.isNotEmpty() || apiId == null) {
            conteudo.addView(
                texto("Último mês pago registrado:\n${formatarNomeMes(cliente.ultimoMesPago)}", 13f)
            )
        }

        conteudo.addView(espaco(10))

        if (apiId != null) {
            conteudo.addView(
                botao("RENOVAR +1 MÊS (PAINEL)", verde, 60, 15f) {
                    confirmarRenovacaoPainel(cliente, referencia)
                }
            )
        }

        conteudo.addView(
            botao("ÚLTIMO MÊS PAGO", azul, 60, 15f) {
                abrirSeletorUltimoMesPago(cliente, referencia)
            }
        )

        if (cliente.contato.isNotEmpty()) {
            conteudo.addView(
                botao("ABRIR WHATSAPP", verde, 60, 15f) {
                    abrirWhatsApp(cliente.contato)
                }
            )
        }

        conteudo.addView(
            botao("EDITAR CLIENTE", cinzaBorda, 60, 15f) {
                navegarPara { mostrarAdicionarCliente(cliente, referencia) }
            }
        )

        conteudo.addView(
            botao("EXCLUIR CLIENTE", vermelho, 60, 15f) {
                confirmarExclusao(cliente)
            }
        )

        conteudo.addView(
            botao("VOLTAR", cinzaBorda, 56, 14f) {
                voltarTela()
            }
        )

        adicionarNaTela(tela, criarAreaCentral(conteudo))
    }

    private fun confirmarRenovacaoPainel(cliente: Cliente, referencia: ReferenciaCliente) {
        val apiId = cliente.apiId ?: return
        val token = ClienteStorage.obterToken(this)
        if (token.isEmpty()) {
            Toast.makeText(this, "Configure o token Bearer da API primeiro.", Toast.LENGTH_LONG).show()
            abrirConfiguracaoApi { confirmarRenovacaoPainel(cliente, referencia) }
            return
        }

        AlertDialog.Builder(this)
            .setTitle("Renovar +1 mês no painel")
            .setMessage("Deseja estender o acesso de ${cliente.nome} (ID #$apiId) em +1 mês no painel Warez?")
            .setNegativeButton("CANCELAR", null)
            .setPositiveButton("RENOVAR +1 MÊS") { _, _ ->
                renovarNoPainel(cliente, apiId, token, referencia)
            }
            .show()
    }

    private fun renovarNoPainel(
        cliente: Cliente,
        apiId: Long,
        token: String,
        referencia: ReferenciaCliente
    ) {
        val dialogo = criarDialogProgresso("Renovando ${cliente.nome} (+1 mês)...")
        dialogo.show()

        executor.execute {
            val resultado = WarezApiClient.estenderCliente(token, apiId, months = 1)
            runOnUiThread {
                if (!atividadeAtiva()) return@runOnUiThread
                try {
                    dialogo.dismiss()
                } catch (_: Exception) {
                }

                when (resultado) {
                    is ApiResult.Success -> {
                        val dados = resultado.data
                        val clientes = carregarClientes()
                        val cli = clientes.find {
                            (it.apiId != null && it.apiId == apiId) ||
                                it.nome.equals(cliente.nome, ignoreCase = true)
                        }
                        if (cli != null) {
                            if (dados.expDate.isNotEmpty()) {
                                cli.expDate = dados.expDate
                                val novoCal = VencimentoUtils.parseIsoParaCalendar(dados.expDate)
                                if (novoCal != null) {
                                    cli.dia = novoCal.get(Calendar.DAY_OF_MONTH)
                                }
                            }
                            if (dados.status != null) {
                                cli.statusApi = dados.status
                            }
                            salvarClientes(clientes)
                            referencia.apiId = cli.apiId
                            referencia.nome = cli.nome
                        }
                        Toast.makeText(this, "${cliente.nome} renovado por +1 mês!", Toast.LENGTH_LONG).show()
                        mostrarDetalhesClientePorReferencia(referencia)
                    }
                    is ApiResult.Error -> {
                        AlertDialog.Builder(this)
                            .setTitle("Erro ao renovar")
                            .setMessage(resultado.message)
                            .setPositiveButton("OK", null)
                            .show()
                    }
                }
            }
        }
    }


    private fun abrirSeletorUltimoMesPago(cliente: Cliente, referencia: ReferenciaCliente) {
        val opcoesLegiveis = mutableListOf<String>()
        val chavesAnoMes = mutableListOf<String>()

        val cal = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, -6)
        }

        val formatoLegivel = SimpleDateFormat("MMMM / yyyy", Locale("pt", "BR"))
        val formatoChave = SimpleDateFormat("yyyy-MM", Locale.US)

        for (i in 0..12) {
            val nomeFormatado = formatoLegivel.format(cal.time).replaceFirstChar { it.uppercase() }
            val chave = formatoChave.format(cal.time)

            opcoesLegiveis.add(nomeFormatado)
            chavesAnoMes.add(chave)

            cal.add(Calendar.MONTH, 1)
        }

        AlertDialog.Builder(this)
            .setTitle("Selecione o último mês quitado:")
            .setItems(opcoesLegiveis.toTypedArray()) { _, qual ->
                val chaveEscolhida = chavesAnoMes[qual]
                val clientes = carregarClientes()
                val cli = clientes.find {
                    (cliente.apiId != null && it.apiId == cliente.apiId) ||
                        it.nome.equals(cliente.nome, ignoreCase = true)
                }
                if (cli != null) {
                    cli.ultimoMesPago = chaveEscolhida
                    salvarClientes(clientes)
                    val avisoApi = if (cli.temExpDateValida()) " (vencimento segue exp_date do painel)" else ""
                    Toast.makeText(this, "Salvo: ${opcoesLegiveis[qual]}$avisoApi", Toast.LENGTH_SHORT).show()
                    mostrarDetalhesClientePorReferencia(referencia)
                }
            }
            .setNegativeButton("CANCELAR", null)
            .show()
    }

    private fun abrirWhatsApp(contato: String) {
        var numero = contato.filter { it.isDigit() }
        if (numero.length == 10 || numero.length == 11) {
            numero = "55$numero"
        }

        if (numero.length < 12) {
            Toast.makeText(this, "Número de WhatsApp inválido.", Toast.LENGTH_SHORT).show()
            return
        }

        try {
            val whatsappIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$numero")).apply {
                setPackage("com.whatsapp")
            }
            try {
                startActivity(whatsappIntent)
            } catch (_: Exception) {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$numero")))
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Não foi possível abrir o WhatsApp.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun confirmarExclusao(cliente: Cliente) {
        AlertDialog.Builder(this)
            .setTitle("Excluir cliente")
            .setMessage("Deseja realmente excluir ${cliente.nome}?")
            .setNegativeButton("CANCELAR", null)
            .setPositiveButton("EXCLUIR") { _, _ ->
                val clientes = carregarClientes()
                clientes.removeAll {
                    (cliente.apiId != null && it.apiId == cliente.apiId) ||
                        it.nome.equals(cliente.nome, ignoreCase = true)
                }
                salvarClientes(clientes)
                voltarTela()
            }
            .show()
    }
}
