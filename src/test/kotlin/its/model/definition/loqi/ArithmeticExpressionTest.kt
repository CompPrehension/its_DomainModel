package its.model.definition.loqi

import its.model.definition.DomainModel
import its.model.definition.DomainNonConformityException
import its.model.definition.types.DoubleType
import its.model.definition.types.IntegerType
import its.model.expressions.InvalidExpressionException
import its.model.expressions.literals.BooleanLiteral
import its.model.expressions.literals.IntegerLiteral
import its.model.expressions.literals.ValueLiteral
import its.model.expressions.operators.IfThen
import its.model.expressions.visitors.LiteralBehaviour
import its.model.nodes.QuestionNode
import its.model.nodes.xml.DecisionTreeXMLBuilder
import its.model.nodes.xml.DecisionTreeXMLWriter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ArithmeticExpressionTest {

    /** Проверка диапазона с отрицательной границей сохраняет оба сравнения после записи в LOQI. */
    @Test
    fun negativeLowerBoundSurvivesTreeRoundTrip() {
        // Arrange.
        val domain = DomainLoqiBuilder.buildDomain("class Item { obj prop i: int; }".reader())
        val tree = TreeLoqiBuilder.buildTree("""
            tpg InRange(A: Item) {
                ask (A.i < 5 and (A.i > -1)) {
                    true -> { conclude: correct };
                    false -> { conclude: error };
                }
            }
        """.reader())

        // Act.
        val restored = TreeLoqiBuilder.buildTree(TreeLoqiWriter.getWrittenTree(tree).reader())
        restored.validate(domain)

        // Assert.
        val question = restored.mainBranch.start as QuestionNode
        assertEquals("A.i < 5 and A.i > -1", question.expr.description)
        assertEquals("A.i < 5 or A.i > -0.5", OperatorLoqiBuilder.buildExp("A.i<5 or A.i>-0.5").description)
    }

    /** После чтения параметризованного свойства знак минус задаёт вычитание. */
    @Test
    fun subtractFromIndexedProperty() {
        // Arrange.
        val domain = DomainLoqiBuilder.buildDomain("""
            class Item {
                obj prop p<index: int{-1, 1}>: int;
                obj prop q<enabled: bool>: int;
            }
            obj a: Item { p<-1> = 2; p<1> = 3; q<true> = 4; q<false> = 5; }
        """.reader())

        // Act & Assert.
        for (source in listOf("obj:a.p<1> - 1", "obj:a.p<-1>-1", "obj:a.q<(true and false)> - 1")) {
            val saved = OperatorLoqiBuilder.buildExp(source).description
            assertEquals(IntegerType(), OperatorLoqiBuilder.buildExp(saved).resolvedType(domain))
        }
        assertFailsWith<DomainNonConformityException> {
            OperatorLoqiBuilder.buildExp("obj:a.p<0> - 1").validate(domain)
        }
    }

    /** Правило выбора позиции, записанное лямбдой, сохраняется при обмене деревом через LOQI и XML. */
    @Test
    fun computedPositionSurvivesTreeRoundTrip() {
        // Arrange.
        val domain = DomainLoqiBuilder.buildDomain("""
            class Container { rel item<index: int>(Item); }
            class Item { obj prop position: int; }
        """.reader())
        val tree = TreeLoqiBuilder.buildTree("""
            lambda offset(i: int, n: int) = i-(n-1)+2;
            tpg AtOffset(C: Container, I: Item) {
                ask (C->item<offset(I.position, 4)> == I) {
                    true -> { conclude: correct };
                    false -> { conclude: error };
                }
            }
        """.reader())

        // Act.
        val xml = DecisionTreeXMLWriter.decisionTreeToXmlString(tree)
        val loqi = TreeLoqiWriter.getWrittenTree(DecisionTreeXMLBuilder.fromXMLString(xml))
        val restored = TreeLoqiBuilder.buildTree(loqi.reader())
        restored.validate(domain)

        // Assert.
        val question = restored.mainBranch.start as QuestionNode
        assertEquals("C->item<I.position - (4 - 1) + 2> == I", question.expr.description)
    }

    /** При смешении числовых типов результат вещественный, а целый индекс остаётся целым. */
    @Test
    fun arithmeticPreservesIntegerIndicesAndPromotesMixedNumbers() {
        // Arrange.
        val domain = DomainModel()

        // Act & Assert.
        assertEquals(IntegerType(), OperatorLoqiBuilder.buildExp("-2147483648--1").resolvedType(domain))
        assertEquals(DoubleType(), OperatorLoqiBuilder.buildExp("1 - 2.5").resolvedType(domain))
        assertEquals(DoubleType(), OperatorLoqiBuilder.buildExp("-3.5 + 2").resolvedType(domain))
        assertEquals(DoubleType(), OperatorLoqiBuilder.buildExp("(true ? 1 : 2.5) + 1").resolvedType(domain))
    }

    /** При определении числового типа корректного условия валидатор не форматирует его ветви. */
    @Test
    fun validConditionalNeedsNoDiagnosticText() {
        // Arrange.
        val number = object : ValueLiteral<Int, IntegerType>(1, IntegerType()) {
            override fun <I> use(behaviour: LiteralBehaviour<I>): I =
                error("Unexpected rendering of a valid numeric operand")
        }
        val expression = IfThen(BooleanLiteral(true), number, IntegerLiteral(2))

        // Act.
        val (type, results) = expression.validateAndGet(DomainModel())

        // Assert.
        results.throwAll()
        assertEquals(IntegerType(), type)
    }

    /** Строки и логические значения нельзя использовать как числа при проверке модели. */
    @Test
    fun arithmeticRejectsNonnumericOperands() {
        // Arrange.
        val domain = DomainModel()

        // Act & Assert.
        val error = assertFailsWith<InvalidExpressionException> { OperatorLoqiBuilder.buildExp("1 + '2'").validate(domain) }
        assertEquals("Operator + requires numeric operands, got 'IntegerType{1}' and 'StringType'", error.message)
        assertFailsWith<InvalidExpressionException> { OperatorLoqiBuilder.buildExp("true - 1").validate(domain) }
    }

    /** Присваивание допустимо, если весь диапазон источника укладывается в диапазон свойства, включая границы. */
    @Test
    fun assignmentRequiresFullRangeContainment() {
        // Arrange.
        val domain = DomainLoqiBuilder.buildDomain("""
            class Item {
                obj prop full: int[0, 10];
                obj prop middle: int[2, 5];
                obj prop left: int[0, 5];
                obj prop right: int[2, 10];
            }
            obj a: Item { full = 3; middle = 3; left = 3; right = 3; }
        """.reader())

        // Act & Assert.
        OperatorLoqiBuilder.buildExp("obj:a.full = obj:a.middle").validate(domain)
        OperatorLoqiBuilder.buildExp("obj:a.full = obj:a.left").validate(domain)
        OperatorLoqiBuilder.buildExp("obj:a.full = obj:a.right").validate(domain)
        assertFailsWith<DomainNonConformityException> {
            OperatorLoqiBuilder.buildExp("obj:a.middle = obj:a.left").validate(domain)
        }
        assertFailsWith<DomainNonConformityException> {
            OperatorLoqiBuilder.buildExp("obj:a.middle = obj:a.right").validate(domain)
        }
    }

    /** Знак числового значения сохраняется в фактах ситуации и допускается на границе диапазона. */
    @Test
    fun situationRecordsNegativeValues() {
        // Arrange.
        val source = """
            class Position {
                obj prop index: int[-5, 5];
                obj prop offset: double[-2.5, 2.5];
            }
            obj last: Position { index = -1; offset = -1.5; }
        """

        // Act.
        val domain = DomainLoqiBuilder.buildDomain(source.reader())
        domain.validateAndThrow()

        // Assert.
        val last = domain.objects.get("last")!!
        assertEquals(-1, last.getPropertyValue("index"))
        assertEquals(-1.5, last.getPropertyValue("offset"))
    }
}
