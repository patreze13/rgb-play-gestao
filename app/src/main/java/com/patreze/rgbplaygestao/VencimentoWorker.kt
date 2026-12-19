package com.patreze.rgbplaygestao

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

class VencimentoWorker(
    private val contexto: Context,
    parametros: WorkerParameters
) : Worker(contexto, parametros) {

    override fun doWork(): Result {
        return try {
            val clientes = ClienteStorage.carregarClientes(contexto)
            val clientesNotificar = mutableListOf<Pair<Cliente, Long>>()

            for (cliente in clientes) {
                val pendente = VencimentoUtils.obterVencimentoPendente(cliente) ?: continue
                val dias = VencimentoUtils.diasAte(pendente)

                if (dias <= 3L) {
                    clientesNotificar.add(cliente to dias)
                }
            }

            if (clientesNotificar.isNotEmpty()) {
                clientesNotificar.sortBy { it.second }
                val mensagemFinal = if (clientesNotificar.size == 1) {
                    val (cli, dias) = clientesNotificar.first()
                    val statusTexto = when {
                        dias < 0L -> "venceu há ${-dias} dia(s)"
                        dias == 0L -> "vence hoje"
                        dias == 1L -> "vence amanhã"
                        else -> "vence em $dias dias"
                    }
                    "${cli.nome} $statusTexto!"
                } else {
                    val nomes = clientesNotificar.joinToString(", ") { it.first.nome }
                    "${clientesNotificar.size} clientes vencendo/vencidos: $nomes"
                }
                NotificacaoVencimento.mostrar(contexto, mensagemFinal)
            }

            Result.success()
        } catch (_: Exception) {
            Result.failure()
        }
    }
}
