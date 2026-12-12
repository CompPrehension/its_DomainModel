package its.model.build.xml

import org.w3c.dom.Element
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class XMLBuilderTest {
    private open class TextBuilder : XMLBuilder<ElementBuildContext, String>() {
        override fun createBuildContext(el: Element, buildClass: KClass<*>) = ElementBuildContext(el, buildClass)
        override fun createException(message: String) = XMLBuildException(message)

        @BuildForTags(["Title"])
        protected fun read(el: Element): String = el.textContent
    }

    private class DocumentBuilder : TextBuilder() {
        @BuildForTags(["Link"])
        private fun read(el: ElementBuildContext) = el.getRequiredAttribute("href")
    }

    /** Расширенный формат документа сохраняет поддержку заголовков и добавляет ссылки. */
    @Test
    fun extendedDocumentAcceptsBothTitlesAndLinks() {
        // Arrange.
        val builder = DocumentBuilder()

        // Act.
        val title = builder.buildFromXMLString("<Title>Раздел</Title>")
        val link = builder.buildFromXMLString("""<Link href="#section"/>""")

        // Assert.
        assertEquals("Раздел", title)
        assertEquals("#section", link)
    }

    /** При отсутствии адреса ссылки вызывающий код получает ошибку формата XML. */
    @Test
    fun missingLinkTargetRaisesXmlBuildError() {
        // Arrange.
        val builder = DocumentBuilder()

        // Act & Assert.
        assertFailsWith<XMLBuildException> { builder.buildFromXMLString("<Link/>") }
    }
}
