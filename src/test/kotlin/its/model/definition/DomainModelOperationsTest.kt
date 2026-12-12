package its.model.definition

import its.model.definition.loqi.DomainLoqiBuilder
import its.model.definition.loqi.LoqiDomainBuildException
import java.io.StringReader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class DomainModelOperationsTest {
    private fun domain(text: String) = StringReader(text).use(DomainLoqiBuilder::buildDomain)

    /** Ситуация разрешает ссылки вперёд и переменные, не меняя базовую модель. */
    @Test
    fun situationResolvesForwardLinksInItsOwnCopy() {
        // Arrange.
        val base = domain("class Item { rel next(Item); } obj first : Item")
        val input = StringReader("var X = a /* start */ obj a : Item { next(b); } obj b : Item")

        // Act.
        val situation = DomainLoqiBuilder.buildSituation(base, input)

        // Assert.
        val a = situation.variables.get("X")!!.valueObject
        assertEquals("b", a.getRelationshipLink("next").objects.single().name)
        assertEquals(listOf("first", "a", "b"), situation.objects.map { it.name })
        assertEquals(listOf("first"), base.objects.map { it.name })
    }

    /** Ситуация может дополнить объект базы и сослаться на объявленный позже подкласс. */
    @Test
    fun situationMergesAdditionalFactsWithExistingObject() {
        // Arrange.
        val base = domain("class Item { rel next(Item); } obj first : Item")
        val input = StringReader("obj b : Book obj first : Item { next(b); } class Book : Item")

        // Act.
        val situation = DomainLoqiBuilder.buildSituation(base, input)

        // Assert.
        val first = situation.objects.get("first")!!
        assertEquals("Book", first.getRelationshipLink("next").objects.single().className)
        assertNull(base.objects.get("b"))
    }

    /** Ошибка синтаксиса имеет приоритет над переполнением числа в начале файла. */
    @Test
    fun syntaxErrorPrecedesInvalidPropertyInSituation() {
        // Arrange.
        val base = domain("class Item { obj prop x: int; }")
        val text = "obj a : Item { x = 2147483648; }\nobj b : Item {"

        // Act.
        val error = assertFailsWith<LoqiDomainBuildException> {
            DomainLoqiBuilder.buildSituation(base, StringReader(text))
        }

        // Assert.
        val expected = assertFailsWith<LoqiDomainBuildException> { domain(text) }
        assertEquals(expected.message, error.message)
    }

    /** Для ссылки на себя с лишним аргументом сообщается об ошибке количества объектов. */
    @Test
    fun selfLinkRejectsExtraTarget() {
        // Arrange.
        val base = domain("class Item { rel next(Item); }")
        val input = StringReader("obj a : Item { next(a, a); }")

        // Act.
        val error = assertFailsWith<InvalidDomainDefinitionException> {
            DomainLoqiBuilder.buildSituation(base, input)
        }

        // Assert.
        assertEquals("Invalid object count: 1 expected, but got 2 (in statement a=>next(a, a))", error.message)
    }

    /** В готовой ситуации все объекты связи должны быть определены. */
    @Test
    fun situationRejectsUnresolvedLinks() {
        // Arrange.
        val base = domain("class Item { rel next(Item); }")
        val input = StringReader("obj a : Item { next(missing); }")

        // Act & Assert.
        assertFailsWith<UnknownDomainDefinitionException> { DomainLoqiBuilder.buildSituation(base, input) }
    }

    /** После удаления свойства базового класса оно исчезает у всех экземпляров подкласса. */
    @Test
    fun removingInheritedPropertyUpdatesAllInstances() {
        // Arrange.
        val model = domain("class Item { obj prop x: int; } class Book : Item obj a : Book obj b : Book")
        val a = model.objects.get("a")!!
        val b = model.objects.get("b")!!
        assertNotNull(a.findPropertyDef("x"))
        val properties = model.classes.get("Item")!!.declaredProperties.iterator()
        properties.next()

        // Act.
        properties.remove()

        // Assert.
        assertNull(a.findPropertyDef("x"))
        assertNull(b.findPropertyDef("x"))
    }

    /** Ссылки из фрагмента должны разрешиться после подключения схемы и остальных объектов. */
    @Test
    fun forwardReferencesAreCheckedAfterMerge() {
        // Arrange.
        val fragment = domain("obj a : Thing { x = 1; next(b); }")
        val model = domain("class Thing { obj prop x: int; rel next(Thing); }")

        // Act.
        model.addMerge(fragment)

        // Assert.
        assertFailsWith<UnknownDomainDefinitionException> { model.validateAndThrow() }
        model.addMerge(domain("obj b : Thing"))
        model.validateAndThrow()
        assertEquals("b", model.objects.get("a")!!.getRelationshipLink("next").objects.single().name)
    }

    /** Объявление класса в конце файла не позволяет пропустить неверный тип свойства. */
    @Test
    fun lateClassDeclarationRevealsInvalidValue() {
        // Arrange.
        val text = """obj a : Thing { x = "wrong"; } class Thing { obj prop x: int; }"""

        // Act & Assert.
        val error = assertFailsWith<LoqiDomainBuildException> { domain(text) }
        assertEquals(InvalidDomainDefinitionException::class, error.cause!!::class)
    }

    @Test
    fun `subtract retains changed values and links but removes matching statements`() {
        val left = domain("obj a : Thing { x = 1; y = 5; next(b); }")
        val right = domain("obj a : Thing { x = 2; y = 5; next(c); }")
        left.subtract(right)
        val a = assertNotNull(left.objects.get("a"))
        assertEquals(listOf("x" to 1), a.definedPropertyValues.map { it.propertyName to it.value })
        assertEquals(listOf(listOf("b")), a.relationshipLinks.map { it.objectNames })
    }

    @Test
    fun `merge rejects changed property values on the same object`() {
        val left = domain("obj a : Thing { x = 1; }")
        val right = domain("obj a : Thing { x = 2; }")
        assertFailsWith<InvalidDomainDefinitionException> { left.addMerge(right) }
        assertEquals(1, left.objects.get("a")!!.definedPropertyValues.single().value)
    }

    /** Две разные цели нарушают ограничение на одну исходящую связь. */
    @Test
    fun singleTargetRelationshipRejectsTwoTargets() {
        // Arrange.
        val text = """
            class Thing { rel next(Thing): {* -> 1}; }
            obj a : Thing { next(b); next(c); }
            obj b : Thing
            obj c : Thing
        """.trimIndent()

        // Act & Assert.
        val error = assertFailsWith<LoqiDomainBuildException> { domain(text) }
        assertEquals(InvalidDomainDefinitionException::class, error.cause!!::class)
    }

    @Test
    fun `merge identical links does not violate relationship cardinality`() {
        val model = domain("""
            class Thing { rel next(Thing): {1 -> 1}; }
            obj a : Thing { next(b); }
            obj b : Thing
        """.trimIndent())
        model.addMerge(model.copy())
        model.validateAndThrow()
        assertEquals(1, model.objects.get("a")!!.relationshipLinks.size)
    }

    @Test
    fun `merge retains distinct links and subtract compares relationship parameters`() {
        val left = domain("obj a : Thing { next<1>(b); }")
        val right = domain("obj a : Thing { next<2>(b); next<1>(c); }")
        left.subtract(right)
        assertEquals(1, left.objects.get("a")!!.relationshipLinks.size)
        left.addMerge(right)
        assertEquals(3, left.objects.get("a")!!.relationshipLinks.size)
        left.subtract(right)
        val remaining = left.objects.get("a")!!.relationshipLinks.single()
        assertEquals(listOf("b"), remaining.objectNames)
        assertEquals(OrderedParamsValues(listOf(1)), remaining.paramsValues)
    }
}
