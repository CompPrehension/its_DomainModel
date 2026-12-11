package its.model.expressions.operators

import its.model.definition.DomainModel
import its.model.definition.types.DoubleType
import its.model.definition.types.IntegerType
import its.model.definition.types.NumericType
import its.model.definition.types.Type
import its.model.expressions.ExpressionContext
import its.model.expressions.ExpressionValidationResults
import its.model.expressions.Operator
import its.model.expressions.visitors.OperatorBehaviour

/** Сумма или разность двух числовых выражений. */
class ArithmeticExpression(
    val left: Operator,
    val operation: Operation,
    val right: Operator,
) : Operator() {
    enum class Operation(val symbol: String) {
        ADD("+"), SUBTRACT("-")
    }

    override val children = listOf(left, right)

    override fun validateAndGetType(
        domainModel: DomainModel,
        results: ExpressionValidationResults,
        context: ExpressionContext,
    ): Type<*> {
        val leftType = left.validateAndGetType(domainModel, results, context)
        val rightType = right.validateAndGetType(domainModel, results, context)
        results.checkValid(
            leftType is NumericType && rightType is NumericType,
            "Operator ${operation.symbol} requires numeric operands, got '$leftType' and '$rightType'"
        )
        return if (leftType is DoubleType || rightType is DoubleType) DoubleType() else IntegerType()
    }

    override fun <I> use(behaviour: OperatorBehaviour<I>): I = behaviour.process(this)
}
