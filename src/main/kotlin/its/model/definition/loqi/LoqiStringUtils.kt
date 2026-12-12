package its.model.definition.loqi

/**
 * Вспомогательные функции для работы со строками
 */
internal object LoqiStringUtils {
    /**
     * Список ключевых слов в LOQI
     */
    val keywords = LoqiGrammarLexer.VOCABULARY.let {
        //Предполагаем, что названия всех токенов в грамматике, длиной в 2 и больше символа - ключевые слова
        val maxTokenType = it.maxTokenType
        val keywords = mutableListOf<String>()
        for (i in 0..maxTokenType) {
            val tokenName = it.getLiteralName(i)
            if (tokenName.isNullOrBlank() || tokenName.length < 2) continue
            keywords.add(tokenName.removeSurrounding("'"))
        }
        keywords as List<String>
    }

    fun String.isSimpleLoqiName(): Boolean {
        return this.matches("[a-zA-Z\$_][a-zA-Z0-9\$_]*".toRegex()) && !keywords.contains(this)
    }

    fun String.toLoqiName(): String {
        return if (!this.isSimpleLoqiName()) "`$this`" else this
    }

    /**
     * Части квалифицированного имени вызова: пространства имен и имя процедуры
     */
    fun LoqiGrammarParser.NamespaceResolutionContext.getParts(): List<String> =
        (listOfNotNull(FRAGMENT()) + ID()).map { it.text.removeSurrounding("`") }


    val knownSequences = listOf(
        "\\" to "\\\\", //Важно что просто слеши заменяются первыми
        "\b" to "\\b",
        "\t" to "\\t",
        "\n" to "\\n",
        "\r" to "\\r",
        "\'" to "\\'",
        "\"" to "\\\"",
    )

    private val escapedCharacters = knownSequences.associate { (value, escape) -> escape.last() to value.single() }

    fun String.extractEscapes(): String {
        if ('\\' !in this) return this
        // Разбираем строку за один проход, иначе "\\b" превращается в backspace вместо границы слова в regex.
        return buildString(length) {
            val input = this@extractEscapes.iterator()
            for (ch in input) {
                if (ch == '\\' && input.hasNext()) {
                    val code = input.nextChar()
                    val value = escapedCharacters[code]
                    if (value == null) append('\\').append(code) else append(value)
                } else append(ch)
            }
        }
    }

    fun String.insertEscapes(): String {
        var out = this
        for (sequencePair in knownSequences) {
            out = out.replace(sequencePair.first, sequencePair.second)
        }
        return out
    }
}
