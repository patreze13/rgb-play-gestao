package com.patreze.rgbplaygestao

import android.util.Log
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class ClienteApiDto(
    val id: Long,
    val username: String,
    val status: Int?,
    val expDate: String,
    val whatsapp: String,
    val planName: String,
    val notes: String
)

data class ExtensaoApiDto(
    val id: Long,
    val expDate: String,
    val status: Int?
)

sealed class ApiResult<out T> {
    data class Success<out T>(val data: T) : ApiResult<T>()
    data class Error(val httpCode: Int?, val message: String) : ApiResult<Nothing>()
}

object WarezApiClient {

    const val BASE_URL = "https://mcapi.knewcms.com:2087"
    private const val TAG = "WarezApiClient"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun buscarClientesAtivos(tokenRaw: String): ApiResult<List<ClienteApiDto>> {
        val token = ClienteStorage.sanitizarToken(tokenRaw)
        if (token.isEmpty()) {
            return ApiResult.Error(null, "Token da API não configurado.")
        }

        val todos = mutableListOf<ClienteApiDto>()
        var paginaAtual = 1
        var totalPaginas = 1

        try {
            while (paginaAtual <= totalPaginas) {
                val url = if (paginaAtual == 1) {
                    "$BASE_URL/lines?is_trial=0&trash=0&quantityPerPage=100"
                } else {
                    "$BASE_URL/lines?is_trial=0&trash=0&quantityPerPage=100&page=$paginaAtual"
                }

                val request = Request.Builder()
                    .url(url)
                    .get()
                    .header("Authorization", "Bearer $token")
                    .header("Accept", "application/json")
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    val corpo = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        Log.e(TAG, "GET /lines HTTP ${response.code}: $corpo")
                        return ApiResult.Error(response.code, formatarErroHttp(response.code, corpo))
                    }

                    val json = JSONObject(corpo)
                    val items = json.optJSONArray("items")
                    if (items != null) {
                        for (i in 0 until items.length()) {
                            val obj = items.optJSONObject(i) ?: continue
                            val id = obj.optLong("id", 0L)
                            val username = limparStringJson(obj, "username")
                            if (id <= 0L || username.isEmpty()) continue

                            val status = if (obj.has("status") && !obj.isNull("status")) obj.optInt("status") else null
                            val expDate = limparStringJson(obj, "exp_date").ifEmpty { limparStringJson(obj, "expDate") }
                            val planObj = obj.optJSONObject("plan")
                            val planName = if (planObj != null) limparStringJson(planObj, "name") else ""

                            todos.add(
                                ClienteApiDto(
                                    id = id,
                                    username = username,
                                    status = status,
                                    expDate = expDate,
                                    whatsapp = limparStringJson(obj, "whatsapp"),
                                    planName = planName,
                                    notes = limparStringJson(obj, "notes")
                                )
                            )
                        }
                    }

                    totalPaginas = json.optInt("pagesQuantity", 1).coerceAtLeast(1)
                    if (paginaAtual > 50) break
                }

                paginaAtual++
            }

            return ApiResult.Success(todos)
        } catch (e: Exception) {
            Log.e(TAG, "Falha em GET /lines: ${e.message}")
            return ApiResult.Error(null, "Falha de conexão: ${e.message ?: "erro desconhecido"}")
        }
    }

    fun estenderCliente(tokenRaw: String, clienteId: Long, months: Int = 1): ApiResult<ExtensaoApiDto> {
        val token = ClienteStorage.sanitizarToken(tokenRaw)
        if (token.isEmpty()) {
            return ApiResult.Error(null, "Token da API não configurado.")
        }
        if (clienteId <= 0L) {
            return ApiResult.Error(null, "Cliente sem ID válido do painel Warez.")
        }

        val payload = JSONObject().apply {
            put("months", months)
        }.toString()

        val request = Request.Builder()
            .url("$BASE_URL/lines/v2/extend/$clienteId")
            .patch(payload.toRequestBody(JSON_MEDIA_TYPE))
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                val corpo = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    Log.e(TAG, "PATCH /lines/v2/extend/$clienteId HTTP ${response.code}: $corpo")
                    return ApiResult.Error(response.code, formatarErroHttp(response.code, corpo))
                }

                val json = JSONObject(corpo)
                val expDate = limparStringJson(json, "exp_date").ifEmpty { limparStringJson(json, "expDate") }
                val status = if (json.has("status") && !json.isNull("status")) json.optInt("status") else null
                val idRetornado = json.optLong("id", clienteId)

                ApiResult.Success(ExtensaoApiDto(id = idRetornado, expDate = expDate, status = status))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Falha em PATCH /lines/v2/extend/$clienteId: ${e.message}")
            ApiResult.Error(null, "Falha de conexão: ${e.message ?: "erro desconhecido"}")
        }
    }

    private fun limparStringJson(obj: JSONObject, chave: String): String {
        if (!obj.has(chave) || obj.isNull(chave)) return ""
        val valor = obj.optString(chave, "").trim()
        return if (valor.equals("null", ignoreCase = true)) "" else valor
    }

    private fun formatarErroHttp(codigo: Int, corpo: String): String {
        val mensagemApi = extrairMensagemErro(corpo)
        val descricaoBase = when (codigo) {
            401 -> "Token inválido ou expirado (401)."
            403 -> "Sem permissão ou créditos insuficientes (403)."
            404 -> "Recurso não encontrado no painel (404)."
            429 -> "Muitas requisições em pouco tempo (429). Aguarde e tente novamente."
            in 500..599 -> "Erro interno do servidor Warez ($codigo)."
            else -> "Erro HTTP $codigo."
        }
        return if (mensagemApi.isNotEmpty()) "$descricaoBase $mensagemApi" else descricaoBase
    }

    private fun extrairMensagemErro(corpo: String): String {
        if (corpo.isBlank()) return ""
        return try {
            val json = JSONObject(corpo)
            val msg = json.opt("message")
            when (msg) {
                is String -> msg.trim()
                else -> {
                    val err = json.optString("error", "").trim()
                    if (err.equals("null", ignoreCase = true)) "" else err
                }
            }
        } catch (_: Exception) {
            ""
        }
    }
}
