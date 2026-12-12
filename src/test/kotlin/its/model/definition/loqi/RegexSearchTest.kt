package its.model.definition.loqi

import its.model.definition.DomainModel
import its.model.definition.types.BooleanType
import its.model.expressions.InvalidExpressionException
import its.model.expressions.xml.ExpressionXMLBuilder
import its.model.expressions.xml.ExpressionXMLWriter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RegexSearchTest {
    /** После записи в XML и LOQI в шаблоне сохраняются границы слова. */
    @Test
    fun wordBoundariesSurviveRoundTrip() {
        // Arrange.
        val source = """text:regex("foo bar", "\\bbar\\b")"""
        val expression = OperatorLoqiBuilder.buildExp(source)

        // Act.
        val xml = ExpressionXMLWriter.expressionToXmlString(expression)
        val loqi = ExpressionXMLBuilder.fromXMLString(xml).description
        val restored = OperatorLoqiBuilder.buildExp(loqi)

        // Assert.
        assertEquals(source, loqi)
        assertEquals(BooleanType, restored.resolvedType(DomainModel()))
    }

    /** При загрузке модели поиск требует строку и корректный шаблон, заданный литералом. */
    @Test
    fun invalidSearchIsRejectedBeforeEvaluation() {
        // Arrange.
        val domain = DomainModel()

        // Act & Assert.
        assertFailsWith<InvalidExpressionException> { OperatorLoqiBuilder.buildExp("text:regex(42, 'x')").validate(domain) }
        assertFailsWith<InvalidExpressionException> { OperatorLoqiBuilder.buildExp("text:regex('x', '[')") }
        assertFailsWith<InvalidExpressionException> { OperatorLoqiBuilder.buildExp("text:regex('x', true ? 'x' : 'y')") }
        assertFailsWith<InvalidExpressionException> { OperatorLoqiBuilder.buildExp("text:regex('x')") }
    }
}
