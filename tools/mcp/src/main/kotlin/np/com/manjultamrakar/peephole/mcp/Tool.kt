package np.com.manjultamrakar.peephole.mcp

internal class Tool(
    val name: String,
    private val title: String,
    private val description: String,
    private val parameters: List<Parameter>,
    private val changesData: Boolean = false,
    val run: (Arguments) -> Map<String, Any?>,
) {
    fun describe(): Map<String, Any?> = mapOf(
        "name" to name,
        "title" to title,
        "description" to description,
        "inputSchema" to buildMap {
            put("type", "object")
            put("properties", parameters.associate { it.name to it.schema() })
            val required = parameters.filter { it.required }.map { it.name }
            if (required.isNotEmpty()) put("required", required)
        },
        "annotations" to mapOf("readOnlyHint" to !changesData, "destructiveHint" to changesData, "openWorldHint" to false),
    )
}

internal class Parameter(
    val name: String,
    private val type: String,
    private val description: String,
    val required: Boolean = false,
    private val options: List<String>? = null,
) {
    fun schema(): Map<String, Any?> = buildMap {
        put("type", type)
        put("description", description)
        options?.let { put("enum", it) }
    }
}

internal class Arguments(private val values: Map<*, *>) {
    fun string(name: String): String? = when (val v = values[name]) {
        null -> null
        is String -> v.takeIf { it.isNotEmpty() }
        else -> throw ToolException("\"$name\" must be a string")
    }

    fun required(name: String): String = string(name) ?: throw ToolException("\"$name\" is required")

    fun int(name: String, default: Int, range: IntRange): Int = when (val v = values[name]) {
        null -> default
        is Number -> v.toLong().coerceIn(range.first.toLong(), range.last.toLong()).toInt()
        else -> throw ToolException("\"$name\" must be a number")
    }

    fun boolean(name: String): Boolean = when (val v = values[name]) {
        null -> false
        is Boolean -> v
        else -> throw ToolException("\"$name\" must be true or false")
    }

    fun <T> option(name: String, options: Map<String, T>): T? =
        string(name)?.let { options[it] ?: throw ToolException("\"$name\" must be one of ${options.keys.joinToString()}") }
}
