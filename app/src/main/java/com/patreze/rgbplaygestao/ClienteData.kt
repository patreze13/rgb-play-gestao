package com.patreze.rgbplaygestao

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class Cliente(
    var nome: String,
    var contato: String,
    var dia: Int,
    var ultimoMesPago: String = "",
    var apiId: Long? = null,
    var username: String = "",
    var expDate: String = "",
    var statusApi: Int? = null,
    var planName: String = "",
    var notes: String = ""
) {
    fun temExpDateValida(): Boolean = VencimentoUtils.parseIsoParaCalendar(expDate) != null
}

enum class StatusVencimento {
    VENCIDO,
    PROXIMO,
    EM_DIA
}

object VencimentoUtils {

    private val fusoSaoPaulo: TimeZone = TimeZone.getTimeZone("America/Sao_Paulo")
    private val fusoUtc: TimeZone = TimeZone.getTimeZone("UTC")
    private val regexIsoFracaoLonga = Regex("""(\.\d{3})\d+""")
    private val regexIsoOffsetComDoisPontos = Regex("""([+-]\d{2}):(\d{2})$""")

    fun agoraInicioDoDia(): Calendar {
        return Calendar.getInstance(fusoSaoPaulo).inicioDoDia()
    }

    fun Calendar.inicioDoDia(): Calendar {
        return (clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
    }

    fun parseIsoParaCalendar(valorIso: String?): Calendar? {
        val bruto = valorIso?.trim().orEmpty()
        if (bruto.isEmpty() || bruto.equals("null", ignoreCase = true)) return null

        var normalizado = bruto
            .replace(regexIsoFracaoLonga, "$1")
            .replace(regexIsoOffsetComDoisPontos, "$1$2")

        if (normalizado.endsWith("Z")) {
            normalizado = normalizado.dropLast(1) + "+0000"
        }

        val formatosComFuso = arrayOf("yyyy-MM-dd'T'HH:mm:ss.SSSZ", "yyyy-MM-dd'T'HH:mm:ssZ")
        for (padrao in formatosComFuso) {
            try {
                val data = SimpleDateFormat(padrao, Locale.US).apply { isLenient = false }.parse(normalizado)
                if (data != null) {
                    return Calendar.getInstance(fusoSaoPaulo).apply { time = data }.inicioDoDia()
                }
            } catch (_: Exception) {
            }
        }

        val formatosSemFuso = arrayOf("yyyy-MM-dd'T'HH:mm:ss.SSS", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd")
        for (padrao in formatosSemFuso) {
            try {
                val data = SimpleDateFormat(padrao, Locale.US).apply {
                    timeZone = fusoSaoPaulo
                    isLenient = false
                }.parse(normalizado)
                if (data != null) {
                    return Calendar.getInstance(fusoSaoPaulo).apply { time = data }.inicioDoDia()
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    fun obterVencimentoPendente(cliente: Cliente): Calendar? {
        val daApi = parseIsoParaCalendar(cliente.expDate)
        if (daApi != null) {
            return daApi
        }

        if (cliente.dia !in 1..31) {
            return null
        }

        val hoje = agoraInicioDoDia()

        if (cliente.ultimoMesPago.isNotEmpty()) {
            val partes = cliente.ultimoMesPago.split("-")
            if (partes.size == 2) {
                val anoPago = partes[0].toIntOrNull()
                val mesPago = partes[1].toIntOrNull()

                if (anoPago != null && mesPago != null && mesPago in 1..12) {
                    return Calendar.getInstance(fusoSaoPaulo).apply {
                        set(anoPago, mesPago - 1, 1, 0, 0, 0)
                        set(Calendar.MILLISECOND, 0)
                        add(Calendar.MONTH, 1)
                        val ultDia = getActualMaximum(Calendar.DAY_OF_MONTH)
                        set(Calendar.DAY_OF_MONTH, minOf(cliente.dia, ultDia))
                    }
                }
            }
        }

        return Calendar.getInstance(fusoSaoPaulo).apply {
            set(hoje.get(Calendar.YEAR), hoje.get(Calendar.MONTH), 1, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
            val ultDia = getActualMaximum(Calendar.DAY_OF_MONTH)
            set(Calendar.DAY_OF_MONTH, minOf(cliente.dia, ultDia))
        }
    }

    fun diasAte(calendario: Calendar): Long {
        val hoje = agoraInicioDoDia()
        val alvo = Calendar.getInstance(fusoSaoPaulo).apply {
            timeInMillis = calendario.timeInMillis
        }.inicioDoDia()

        val hojeUtc = Calendar.getInstance(fusoUtc).apply {
            clear()
            set(hoje.get(Calendar.YEAR), hoje.get(Calendar.MONTH), hoje.get(Calendar.DAY_OF_MONTH))
        }
        val alvoUtc = Calendar.getInstance(fusoUtc).apply {
            clear()
            set(alvo.get(Calendar.YEAR), alvo.get(Calendar.MONTH), alvo.get(Calendar.DAY_OF_MONTH))
        }

        return (alvoUtc.timeInMillis - hojeUtc.timeInMillis) / 86_400_000L
    }

    fun obterStatus(dias: Long): StatusVencimento {
        return when {
            dias < 0L -> StatusVencimento.VENCIDO
            dias in 0L..3L -> StatusVencimento.PROXIMO
            else -> StatusVencimento.EM_DIA
        }
    }

    fun formatarData(calendario: Calendar): String {
        return SimpleDateFormat("dd/MM/yyyy", Locale("pt", "BR")).apply {
            timeZone = fusoSaoPaulo
        }.format(calendario.time)
    }

    fun formatarDiaMes(calendario: Calendar): String {
        return SimpleDateFormat("dd/MM", Locale("pt", "BR")).apply {
            timeZone = fusoSaoPaulo
        }.format(calendario.time)
    }

    fun formatarDataHora(timestampMillis: Long): String {
        return SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR")).apply {
            timeZone = fusoSaoPaulo
        }.format(Date(timestampMillis))
    }

    fun formatarNomeMes(chaveAnoMes: String): String {
        if (chaveAnoMes.isEmpty()) return "Nenhum registrado"
        val partes = chaveAnoMes.split("-")
        if (partes.size != 2) return chaveAnoMes
        val ano = partes[0].toIntOrNull() ?: return chaveAnoMes
        val mes = partes[1].toIntOrNull() ?: return chaveAnoMes
        if (mes !in 1..12) return chaveAnoMes
        val cal = Calendar.getInstance(fusoSaoPaulo).apply {
            clear()
            set(ano, mes - 1, 1)
        }
        return SimpleDateFormat("MMMM / yyyy", Locale("pt", "BR")).apply {
            timeZone = fusoSaoPaulo
        }.format(cal.time).replaceFirstChar { it.uppercase() }
    }

    fun mesAtualChave(): String {
        return SimpleDateFormat("yyyy-MM", Locale.US).apply {
            timeZone = fusoSaoPaulo
        }.format(Date())
    }
}
