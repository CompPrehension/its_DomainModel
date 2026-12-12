package its.model.expressions

import its.model.definition.types.NumericType
import its.model.expressions.operators.IfThen

/** Числовые типы условных выражений, выведенные при проверке деревьев в одной модели. */
class ExpressionTypes private constructor(private val resultTypes: Map<IfThen, NumericType<*>>) {
    operator fun get(expression: IfThen): NumericType<*>? = resultTypes[expression]

    companion object {
        val EMPTY = ExpressionTypes(emptyMap())
    }

    internal class Builder {
        private val resultTypes = mutableMapOf<IfThen, NumericType<*>>()

        fun record(expression: IfThen, type: NumericType<*>) {
            resultTypes[expression] = type
        }

        fun build(): ExpressionTypes =
            if (resultTypes.isEmpty()) EMPTY else ExpressionTypes(java.util.Map.copyOf(resultTypes))
    }
}
