package com.patreze.rgbplaygestao

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

data class ResultadoMesclagem(
    val totalApi: Int,
    val atualizados: Int,
    val adicionados: Int
)

object ClienteStorage {

    const val PREFS_NAME = "rgb_play_gestao"
    const val KEY_CLIENTES = "clientes"
    const val KEY_API_TOKEN = "warez_api_token"
    const val KEY_LAST_SYNC = "warez_last_sync"

    fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun sanitizarToken(rawToken: String): String {
        var limpo = rawToken.trim().replace("\n", "").replace("\r", "")
        if (limpo.startsWith("Bearer ", ignoreCase = true)) {
            limpo = limpo.substring(7).trim()
        }
        return limpo
    }

    fun obterToken(context: Context): String =
        sanitizarToken(prefs(context).getString(KEY_API_TOKEN, "") ?: "")

    fun salvarToken(context: Context, token: String) {
        prefs(context).edit().putString(KEY_API_TOKEN, sanitizarToken(token)).apply()
    }

    fun limparToken(context: Context) {
        prefs(context).edit().remove(KEY_API_TOKEN).apply()
    }

    fun obterUltimaSincronizacao(context: Context): Long =
        prefs(context).getLong(KEY_LAST_SYNC, 0L)

    fun salvarUltimaSincronizacao(context: Context, timestampMillis: Long) {
        prefs(context).edit().putLong(KEY_LAST_SYNC, timestampMillis).apply()
    }

    fun carregarClientes(context: Context): MutableList<Cliente> {
        val lista = mutableListOf<Cliente>()
        val texto = prefs(context).getString(KEY_CLIENTES, "[]") ?: "[]"
        try {
            val array = JSONArray(texto)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val apiIdRaw = if (obj.has("apiId") && !obj.isNull("apiId")) {
                    obj.optLong("apiId", 0L).takeIf { it > 0L }
                } else null
                val statusApiRaw = if (obj.has("statusApi") && !obj.isNull("statusApi")) {
                    obj.optInt("statusApi")
                } else null
                lista.add(
                    Cliente(
                        nome = obj.optString("nome", ""),
                        contato = obj.optString("contato", ""),
                        dia = obj.optInt("dia", 0),
                        ultimoMesPago = obj.optString("ultimoMesPago", ""),
                        apiId = apiIdRaw,
                        username = obj.optString("username", ""),
                        expDate = obj.optString("expDate", ""),
                        statusApi = statusApiRaw,
                        planName = obj.optString("planName", ""),
                        notes = obj.optString("notes", "")
                    )
                )
            }
        } catch (_: Exception) {
        }
        return lista
    }

    fun salvarClientes(context: Context, clientes: List<Cliente>) {
        val array = JSONArray()
        clientes.forEach { cliente ->
            val objeto = JSONObject().apply {
                put("nome", cliente.nome)
                put("contato", cliente.contato)
                put("dia", cliente.dia)
                put("ultimoMesPago", cliente.ultimoMesPago)
                val idApi = cliente.apiId
                if (idApi != null && idApi > 0L) {
                    put("apiId", idApi)
                }
                put("username", cliente.username)
                put("expDate", cliente.expDate)
                val stApi = cliente.statusApi
                if (stApi != null) {
                    put("statusApi", stApi)
                }
                put("planName", cliente.planName)
                put("notes", cliente.notes)
            }
            array.put(objeto)
        }
        prefs(context).edit().putString(KEY_CLIENTES, array.toString()).apply()
    }

    fun mesclarClientesApi(
        context: Context,
        remotos: List<ClienteApiDto>
    ): ResultadoMesclagem {
        val atuais = carregarClientes(context)
        var atualizados = 0
        var adicionados = 0

        for (dto in remotos) {
            val calExp = VencimentoUtils.parseIsoParaCalendar(dto.expDate)
            val diaApi = calExp?.get(Calendar.DAY_OF_MONTH) ?: 0

            val existente = atuais.find { it.apiId != null && it.apiId == dto.id }
                ?: atuais.find {
                    it.username.isNotEmpty() && it.username.equals(dto.username, ignoreCase = true)
                }
                ?: atuais.find {
                    it.apiId == null && it.nome.equals(dto.username, ignoreCase = true)
                }

            if (existente != null) {
                existente.apiId = dto.id
                existente.username = dto.username
                if (dto.expDate.isNotEmpty()) {
                    existente.expDate = dto.expDate
                }
                if (diaApi in 1..31) {
                    existente.dia = diaApi
                }
                if (dto.whatsapp.isNotEmpty()) {
                    existente.contato = dto.whatsapp
                }
                existente.statusApi = dto.status
                existente.planName = dto.planName
                existente.notes = dto.notes
                atualizados++
            } else {
                atuais.add(
                    Cliente(
                        nome = dto.username,
                        contato = dto.whatsapp,
                        dia = diaApi,
                        ultimoMesPago = "",
                        apiId = dto.id,
                        username = dto.username,
                        expDate = dto.expDate,
                        statusApi = dto.status,
                        planName = dto.planName,
                        notes = dto.notes
                    )
                )
                adicionados++
            }
        }

        salvarClientes(context, atuais)
        salvarUltimaSincronizacao(context, System.currentTimeMillis())

        return ResultadoMesclagem(
            totalApi = remotos.size,
            atualizados = atualizados,
            adicionados = adicionados
        )
    }
}
