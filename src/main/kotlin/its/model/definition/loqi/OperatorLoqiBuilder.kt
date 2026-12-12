package its.model.definition.loqi

import its.model.ObjectDefBlueprint
import its.model.ObjectPropertyValueBlueprint
import its.model.RelationshipLinkBlueprint
import its.model.TypedVariable
import its.model.definition.*
import its.model.definition.loqi.LoqiStringUtils.extractEscapes
import its.model.definition.loqi.LoqiStringUtils.getParts
import its.model.definition.loqi.OperatorLoqiBuilder.Companion.buildExp
import its.model.definition.procedures.BuiltinProcedureRegistry
import its.model.definition.procedures.CallableProcedureDef
import its.model.definition.procedures.ProcedureNamespaces
import its.model.definition.procedures.ProcedureRegistry
import its.model.expressions.Operator
import its.model.expressions.literals.*
import its.model.expressions.operators.*
import its.model.expressions.utils.NamedParamsValuesExprList
import its.model.expressions.utils.OrderedParamsValuesExprList
import its.model.expressions.utils.ParamsValuesExprList
import org.antlr.v4.runtime.CharStreams
import org.antlr.v4.runtime.CommonTokenStream
import org.antlr.v4.runtime.tree.ParseTree
import org.antlr.v4.runtime.tree.TerminalNode
import java.io.Reader
import java.io.StringReader
import java.util.*

/**
 * Построение дерева выражений [Operator] на основе текстовой записи
 */
class OperatorLoqiBuilder(
    private val procedureRegistry: ProcedureRegistry = BuiltinProcedureRegistry,
    private val decisionTreeVarNameResolver: DecisionTreeVarNameResolver = DecisionTreeVarNameResolver.IDENTITY,
    private val lambdas: Map<String, RegisteredLambda> = emptyMap(),
) : LoqiGrammarBaseVisitor<Operator>() {

    private data class LambdaInliningContext(
        val arguments: Map<String, Operator>,
    )

    private val lambdaInliningStack = ArrayDeque<LambdaInliningContext>()
    private val lambdaCallStack = ArrayDeque<String>()

    companion object {
        /**
         * Построить дерево выражений
         *
         * @param reader источник
         * @return построенное дерево выражений
         */
        @JvmStatic
        fun buildExp(reader: Reader): Operator {
            val lexer = LoqiGrammarLexer(CharStreams.fromReader(reader))
            val tokens = CommonTokenStream(lexer)
            val parser = LoqiGrammarParser(tokens)

            val errorListener = SyntaxErrorListener()
            lexer.removeErrorListeners()
            parser.removeErrorListeners()
            lexer.addErrorListener(errorListener)
            parser.addErrorListener(errorListener)

            val tree: ParseTree = parser.fullExp().exp()
            errorListener.throwIfAny()

            val builder = OperatorLoqiBuilder()
            return tree.accept(builder)
        }

        /**
         * @see buildExp
         */
        @JvmStatic
        fun buildExp(string: String): Operator {
            return buildExp(StringReader(string))
        }
    }

    private fun getParamsValues(ctx: LoqiGrammarParser.ParamsValuesExprContext?): ParamsValuesExprList {
        if (ctx == null) return ParamsValuesExprList.EMPTY
        return when (ctx) {
            is LoqiGrammarParser.NamedParamsValuesExprContext ->
                NamedParamsValuesExprList(ctx.namedParamValueExpr().associate {
                    it.ID().getName() to visit(it.exp())
                })

            is LoqiGrammarParser.OrderedParamsValuesExprContext ->
                OrderedParamsValuesExprList(ctx.exp().map { visit(it) })

            else -> throw ThisShouldNotHappen()
        }
    }

    private fun getDomainParamsValues(ctx: LoqiGrammarParser.ParamsValuesContext?): its.model.definition.ParamsValues {
        if (ctx == null) return NamedParamsValues(mapOf())
        return when (ctx) {
            is LoqiGrammarParser.NamedParamsValuesContext ->
                NamedParamsValues(ctx.namedParamValue().associate {
                    it.id().getName() to it.value().getValue()
                })

            is LoqiGrammarParser.OrderedParamsValuesContext ->
                OrderedParamsValues(ctx.value().map { it.getValue() })

            else -> throw ThisShouldNotHappen()
        }
    }

    override fun visitAssignExp(ctx: LoqiGrammarParser.AssignExpContext): Operator {
        val left = visit(ctx.exp(0))
        val right = visit(ctx.exp(1))
        if (left is DecisionTreeVarLiteral) {
            return AssignDecisionTreeVar(left.name, right)
        } else if (left is GetPropertyValue) {
            return AssignProperty(left.objectExpr, left.propertyName, left.paramsValues, right)
        }
        throw ThisShouldNotHappen()
    }

    override fun visitGetProperty(ctx: LoqiGrammarParser.GetPropertyContext): Operator {
        return GetPropertyValue(visit(ctx.operand()), ctx.ID().getName(), getParamsValues(ctx.paramsValuesExpr()))
    }

    override fun visitAndExp(ctx: LoqiGrammarParser.AndExpContext): Operator {
        return LogicalAnd(visit(ctx.exp(0)), visit(ctx.exp(1)))
    }

    override fun visitThreewayCompareExp(ctx: LoqiGrammarParser.ThreewayCompareExpContext): Operator {
        return Compare(visit(ctx.exp(0)), visit(ctx.exp(1)))
    }

    override fun visitGetClassExp(ctx: LoqiGrammarParser.GetClassExpContext): Operator {
        return GetClass(visit(ctx.operand()))
    }

    override fun visitValueLiteral(ctx: LoqiGrammarParser.ValueLiteralContext): Operator {
        return ctx.value().getValueLiteral()
    }

    override fun visitObjLiteral(ctx: LoqiGrammarParser.ObjLiteralContext): Operator {
        return ObjectLiteral(ctx.ID().getName())
    }

    override fun visitClassLiteral(ctx: LoqiGrammarParser.ClassLiteralContext): Operator {
        return ClassLiteral(ctx.ID().getName())
    }

    override fun visitCastExp(ctx: LoqiGrammarParser.CastExpContext): Operator {
        return Cast(visit(ctx.exp(0)), visit(ctx.exp(1)))
    }

    override fun visitExistQuantifierExp(ctx: LoqiGrammarParser.ExistQuantifierExpContext): Operator {
        val (selector, condition) =
            if (ctx.exp().size == 2)
                visit(ctx.exp(0)) to visit(ctx.exp(1))
            else
                null to visit(ctx.exp(0))
        return ExistenceQuantifier(
            TypedVariable(ctx.ID(0).getName(), ctx.ID(1).getName()),
            selector,
            condition
        )
    }

    override fun visitOrExp(ctx: LoqiGrammarParser.OrExpContext): Operator {
        return LogicalOr(visit(ctx.exp(0)), visit(ctx.exp(1)))
    }

    override fun visitGetRelationshipParamExp(ctx: LoqiGrammarParser.GetRelationshipParamExpContext): Operator {
        return GetRelationshipParamValue(
            visit(ctx.operand()),
            ctx.ID(0).getName(),
            getParamsValues(ctx.paramsValuesExpr()),
            ctx.relationshipObjectArgs().exp().map { visit(it) },
            ctx.ID(1).getName(),
        )
    }

    override fun visitCheckRelationshipExp(ctx: LoqiGrammarParser.CheckRelationshipExpContext): Operator {
        return CheckRelationship(
            visit(ctx.operand()),
            ctx.ID().getName(),
            getParamsValues(ctx.paramsValuesExpr()),
            ctx.relationshipObjectArgs()?.exp()?.map { visit(it) } ?: emptyList()
        )
    }

    override fun visitAddRelationshipExp(ctx: LoqiGrammarParser.AddRelationshipExpContext): Operator {
        return AddRelationshipLink(
            visit(ctx.exp(0)),
            ctx.ID().getName(),
            getParamsValues(ctx.paramsValuesExpr()),
            ctx.exp().drop(1).map { visit(it) }
        )
    }

    override fun visitRemoveRelationshipExp(ctx: LoqiGrammarParser.RemoveRelationshipExpContext): Operator {
        return RemoveRelationshipLink(
            visit(ctx.exp(0)),
            ctx.ID().getName(),
            getParamsValues(ctx.paramsValuesExpr()),
            ctx.exp().drop(1).map { visit(it) }
        )
    }

    override fun visitAddNewObjectExp(ctx: LoqiGrammarParser.AddNewObjectExpContext): Operator {
        val objectDef = ObjectDefBlueprint(ctx.id().getName())

        ctx.dynamicObjStatement().forEach { objStatement ->
            if (objStatement.dynamicPropertyValueStatement() != null) {
                val propertyStatement = objStatement.dynamicPropertyValueStatement()
                objectDef.properties.add(
                    ObjectPropertyValueBlueprint(
                        propertyStatement.id().getName(),
                        visit(propertyStatement.exp()),
                        getDomainParamsValues(propertyStatement.paramsValues()),
                    )
                )
            } else if (objStatement.dynamicRelationshipLinkStatement() != null) {
                val linkStatement = objStatement.dynamicRelationshipLinkStatement()
                val applyIf = if (linkStatement.getChild(0).text == "(") {
                    visit(linkStatement.exp(0))
                } else {
                    BooleanLiteral(true)
                }
                val linkObjectExprs = if (linkStatement.getChild(0).text == "(") {
                    linkStatement.exp().drop(1).map { visit(it) }
                } else {
                    linkStatement.exp().map { visit(it) }
                }
                objectDef.relationships.add(
                    RelationshipLinkBlueprint(
                        linkStatement.id().getName(),
                        linkObjectExprs,
                        getDomainParamsValues(linkStatement.paramsValues()),
                        applyIf,
                    )
                )
            } else {
                throw ThisShouldNotHappen()
            }
        }

        return AddNewObject(objectDef)
    }

    override fun visitNotExp(ctx: LoqiGrammarParser.NotExpContext): Operator {
        return LogicalNot(visit(ctx.operand()))
    }

    override fun visitIsExp(ctx: LoqiGrammarParser.IsExpContext): Operator {
        return CheckClass(visit(ctx.operand(0)), visit(ctx.operand(1)))
    }

    override fun visitTreeVar(ctx: LoqiGrammarParser.TreeVarContext): Operator {
        val name = ctx.ID().getName()
        val iterator = lambdaInliningStack.descendingIterator()
        while (iterator.hasNext()) {
            val replacement = iterator.next().arguments[name]
            if (replacement != null) {
                return replacement
            }
        }
        return DecisionTreeVarLiteral(decisionTreeVarNameResolver.resolve(name))
    }

    override fun visitArithmeticExp(ctx: LoqiGrammarParser.ArithmeticExpContext): Operator {
        val operation = if (ctx.PLUS() != null) ArithmeticExpression.Operation.ADD else ArithmeticExpression.Operation.SUBTRACT
        return ArithmeticExpression(visit(ctx.operand(0)), operation, visit(ctx.operand(1)))
    }

    override fun visitCompareExp(ctx: LoqiGrammarParser.CompareExpContext): Operator {
        val left = visit(ctx.operand(0))
        val right = ctx.operand(1) ?: return left
        val operator = if (ctx.GREATER() != null) {
            CompareWithComparisonOperator.ComparisonOperator.Greater
        } else if (ctx.GTE() != null) {
            CompareWithComparisonOperator.ComparisonOperator.GreaterEqual
        } else if (ctx.LESS() != null) {
            CompareWithComparisonOperator.ComparisonOperator.Less
        } else {
            CompareWithComparisonOperator.ComparisonOperator.LessEqual
        }
        return CompareWithComparisonOperator(left, operator, visit(right))
    }

    override fun visitBlockExp(ctx: LoqiGrammarParser.BlockExpContext): Operator {
        return Block(ctx.exp().map { visit(it) })
    }

    override fun visitEqualityExp(ctx: LoqiGrammarParser.EqualityExpContext): Operator {
        val operator = if (ctx.EQ() != null) {
            CompareWithComparisonOperator.ComparisonOperator.Equal
        } else {
            CompareWithComparisonOperator.ComparisonOperator.NotEqual
        }
        return CompareWithComparisonOperator(visit(ctx.exp(0)), operator, visit(ctx.exp(1)))
    }

    override fun visitFindByConditionExp(ctx: LoqiGrammarParser.FindByConditionExpContext): Operator {
        return GetByCondition(TypedVariable(ctx.ID(0).getName(), ctx.ID(1).getName()), visit(ctx.exp()))
    }

    override fun visitTernaryIfExp(ctx: LoqiGrammarParser.TernaryIfExpContext): Operator {
        return IfThen(visit(ctx.exp(0)), visit(ctx.exp(1)), visit(ctx.exp(2)))
    }

    override fun visitIfExp(ctx: LoqiGrammarParser.IfExpContext): Operator {
        return IfThen(visit(ctx.exp(0)), visit(ctx.exp(1)), ctx.exp(2)?.let { visit(it) })
    }

    override fun visitForAllQuantifierExp(ctx: LoqiGrammarParser.ForAllQuantifierExpContext): Operator {
        val (selector, condition) =
            if (ctx.exp().size == 2)
                visit(ctx.exp(0)) to visit(ctx.exp(1))
            else
                null to visit(ctx.exp(0))
        return ForAllQuantifier(
            TypedVariable(ctx.ID(0).getName(), ctx.ID(1).getName()),
            selector,
            condition
        )
    }

    override fun visitFindExtremeExp(ctx: LoqiGrammarParser.FindExtremeExpContext): Operator {
        return GetExtreme(
            ctx.ID(1).getName(),
            ctx.ID(2).getName(),
            visit(ctx.exp(1)),
            ctx.ID(0).getName(),
            visit(ctx.exp(0))
        )
    }

    override fun visitVariable(ctx: LoqiGrammarParser.VariableContext): Operator {
        return VariableLiteral(ctx.ID().getName())
    }

    override fun visitParenthesisExp(ctx: LoqiGrammarParser.ParenthesisExpContext): Operator {
        return visit(ctx.exp())
    }

    override fun visitGetByRelationship(ctx: LoqiGrammarParser.GetByRelationshipContext): Operator {
        return GetByRelationship(visit(ctx.operand()), ctx.ID().getName(), getParamsValues(ctx.paramsValuesExpr()))
    }

    override fun visitCallExpr(ctx: LoqiGrammarParser.CallExprContext): Operator {
        val args = ctx.callArgs()?.exp()?.map { visit(it) } ?: emptyList()
        resolveLambda(ctx.namespaceResolution(), args.size)?.let { lambda ->
            return inlineLambda(lambda, args, ctx)
        }
        resolveCallProcedure(ctx.namespaceResolution())?.let { return CallProcedure(it, args) }
        if (ctx.namespaceResolution().text == "text:regex") return RegexSearch.fromArguments(args)
        throw DomainUseException("Procedure `${ctx.namespaceResolution().text}` not found")
    }

    private fun resolveLambda(
        ctx: LoqiGrammarParser.NamespaceResolutionContext,
        arity: Int,
    ): RegisteredLambda? {
        val parts = ctx.getParts()
        if (parts.isEmpty()) {
            return null
        }

        val lambda = when {
            parts.size == 1 -> lambdas[parts[0]]
            parts.dropLast(1) == ProcedureNamespaces.LAMBDA.getScopeParts() -> lambdas[parts.last()]
            else -> null
        } ?: return null

        return lambda.takeIf { it.definition.arguments.size == arity }
    }

    private fun inlineLambda(
        lambda: RegisteredLambda,
        actualArguments: List<Operator>,
        callCtx: LoqiGrammarParser.CallExprContext,
    ): Operator {
        val lambdaName = lambda.definition.qualifiedName
        if (lambdaName in lambdaCallStack) {
            val cycle = (lambdaCallStack + lambdaName).joinToString(" -> ")
            throw LoqiDomainBuildException(callCtx.start.line, "Recursive lambda expansion detected: $cycle")
        }

        val variableMapping = lambda.definition.arguments.zip(actualArguments).associate { (formal, actual) ->
            formal.name to actual
        }

        lambdaCallStack.addLast(lambdaName)
        lambdaInliningStack.addLast(LambdaInliningContext(variableMapping))
        try {
            return visit(lambda.body)
        } finally {
            lambdaInliningStack.removeLast()
            lambdaCallStack.removeLast()
        }
    }

    private fun resolveCallProcedure(ctx: LoqiGrammarParser.NamespaceResolutionContext): CallableProcedureDef? {
        val parts = ctx.getParts()
        if (parts.isEmpty()) {
            return null
        }
        return procedureRegistry.resolve(parts.dropLast(1), parts.last())
    }

    private fun LoqiGrammarParser.IdContext.getName(): String {
        return ID().text.removeSurrounding("`")
    }

    private fun TerminalNode.getName(): String {
        return text.removeSurrounding("`")
    }

    private fun LoqiGrammarParser.ValueContext.getValue(): Any {
        return getValueLiteral().value
    }

    private fun LoqiGrammarParser.ValueContext.getValueLiteral(): ValueLiteral<*, *> {
        if (signedInteger() != null) return IntegerLiteral(signedInteger().text.toInt())
        if (signedDouble() != null) return DoubleLiteral(signedDouble().text.toDouble())
        if (BOOLEAN() != null) return BooleanLiteral(BOOLEAN().text.toBoolean())
        if (STRING() != null) return StringLiteral(STRING().text.extract())
        if (enumValueRef() != null) {
            val enumValue = enumValueRef().getRef()
            return EnumLiteral(enumValue)
        }
        throw ThisShouldNotHappen()
    }

    private fun String.extract(): String {
        var out = this
        if (out.startsWith("\"\"\"") || out.startsWith("'''")) {
            out = out.substring(3, out.length - 3)
            out = out.trimIndent()
        } else if (out.startsWith("\"") || out.startsWith("'")) {
            out = out.substring(1, out.length - 1)
        }
        return out.extractEscapes()
    }

    private fun LoqiGrammarParser.EnumValueRefContext.getRef() =
        EnumValueRef(id(0).ID().getName(), id(1).ID().getName())
}
