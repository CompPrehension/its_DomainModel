package its.model.expressions.operators

import its.model.definition.DomainModel
import its.model.definition.types.BooleanType
import its.model.definition.types.StringType
import its.model.expressions.ExpressionContext
import its.model.expressions.ExpressionValidationResults
import its.model.expressions.InvalidExpressionException
import its.model.expressions.Operator
import its.model.expressions.literals.StringLiteral
import its.model.expressions.visitors.OperatorBehaviour
import java.util.regex.PatternSyntaxException

/** Поиск фрагмента строки по регулярному выражению. */
class RegexSearch(val text: Operator, pattern: StringLiteral) : Operator() {
    override val children = listOf(text, pattern)
    val regex = try {
        Regex(pattern.value)
    } catch (e: PatternSyntaxException) {
        throw InvalidExpressionException("Invalid pattern in text:regex: ${e.message}", e)
    }

    override fun validateAndGetType(
        domainModel: DomainModel,
        results: ExpressionValidationResults,
        context: ExpressionContext,
    ): BooleanType {
        val textType = text.validateAndGetType(domainModel, results, context)
        results.checkValid(textType == StringType) {
            "text:regex requires string input, got '$textType'"
        }
        return BooleanType
    }

    override fun <I> use(behaviour: OperatorBehaviour<I>): I = behaviour.process(this)

    companion object {
        internal fun fromArguments(arguments: List<Operator>): RegexSearch {
            if (arguments.size != 2) throw InvalidExpressionException("text:regex requires two arguments")
            val pattern = arguments[1] as? StringLiteral
                ?: throw InvalidExpressionException("text:regex requires a string literal as its pattern")
            return RegexSearch(arguments[0], pattern)
        }
    }
}
