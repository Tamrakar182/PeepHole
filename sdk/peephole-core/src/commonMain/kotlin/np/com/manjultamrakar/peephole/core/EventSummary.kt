package np.com.manjultamrakar.peephole.core

import np.com.manjultamrakar.peephole.protocol.Direction
import np.com.manjultamrakar.peephole.protocol.InspectorEvent

internal class EventSummary {
    private val pending = HashMap<String, String>()

    fun describe(event: InspectorEvent): String? {
        return when (event) {
            is InspectorEvent.HttpRequest -> {
                val op = event.graphql?.let { " [${it.operationType.name.lowercase()} ${it.operationName ?: ""}]" } ?: ""
                val summary = "${event.method} ${event.url}$op"
                if (pending.size < 1000) pending[event.id] = summary
                "--> $summary"
            }
            is InspectorEvent.HttpResponse ->
                "<-- ${event.code} ${pending.remove(event.id) ?: event.id} (${event.durationMs}ms, ${event.body?.size ?: 0}B)"
            is InspectorEvent.HttpFailure ->
                "<-- FAILED ${pending.remove(event.id) ?: event.id}: ${event.error}"
            is InspectorEvent.WsConnect -> "WS connect ${event.url}"
            is InspectorEvent.WsOpen -> "WS open ${event.id} (${event.code})"
            is InspectorEvent.WsFrame -> {
                val arrow = if (event.direction == Direction.SENT) "↑" else "↓"
                "WS $arrow ${event.id} ${event.label ?: event.frameType.name.lowercase()} (${event.payload.size}B)"
            }
            is InspectorEvent.WsClosing -> "WS closing ${event.id} ${event.code} ${event.reason}"
            is InspectorEvent.WsClosed -> "WS closed ${event.id} ${event.code} ${event.reason}"
            is InspectorEvent.WsFailure -> "WS failed ${event.id}: ${event.error}"
            is InspectorEvent.Hello -> return null
        }
    }
}
