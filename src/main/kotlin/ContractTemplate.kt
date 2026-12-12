package ru.micrup

import com.ibm.icu.text.RuleBasedNumberFormat
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.HexFormat
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

private const val WORD = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
private val documentPart = Regex("word/(document|header[0-9]+|footer[0-9]+)\\.xml")
private val fieldMarker = Regex("\\{\\{\\s*([a-z_]+)\\s*}}")
private const val MAX_TEMPLATE_BYTES = 4 * 1024 * 1024
private const val MAX_UNPACKED_BYTES = 16 * 1024 * 1024
private val russian = Locale.forLanguageTag("ru-RU")
private val contractDateFormat = DateTimeFormatter.ofPattern("dd.MM.uuuu")

@Component
class ContractTemplate(@Value("\${micrup.contract.template:./data/contract-template.docx}") filename: String) {
    private val source = Path.of(filename)
    private val fieldMap = source.resolveSibling(source.fileName.toString().removeSuffix(".docx") + ".fields.json")

    class Draft internal constructor(
        val fields: Set<String>, private val renderDocument: (Map<String, String>) -> ByteArray
    ) {
        fun render(values: Map<String, String>): ByteArray = renderDocument(values)
    }

    private data class Mapping(val field: String, val placeholder: String, val context: String)
    private enum class Format { TEXT, DAY, MONTH, YEAR_SUFFIX, WORDS, KOPECKS }
    private data class BlankMapping(val field: String, val index: Int, val format: Format, val prefix: String, val suffix: String)
    private data class Mappings(val text: List<Mapping>, val blank: List<BlankMapping>)
    private data class Blank(val paragraph: Element, val mapping: BlankMapping)
    private data class Replacement(val field: String, val start: Int, val end: Int)
    private data class Paragraph(val spans: List<Element>, val replacements: List<Replacement>)
    private data class DocumentPart(val dom: Document, val paragraphs: List<Paragraph>, val blanks: List<Blank>)

    fun load(allowedFields: Set<String>): Draft {
        if (!Files.isRegularFile(source)) fail("Оригинал шаблона договора пока не подключён", 503)
        return try {
            loadDocument(allowedFields)
        } catch (_: Exception) {
            fail("Не удалось прочитать поля шаблона договора", 503)
        }
    }

    private fun loadDocument(allowedFields: Set<String>): Draft {
        require(Files.size(source) <= MAX_TEMPLATE_BYTES)
        val parts = linkedMapOf<String, ByteArray>()
        ZipFile(source.toFile()).use { archive ->
            var remaining = MAX_UNPACKED_BYTES
            require(archive.size() <= 512)
            for (entry in archive.entries()) {
                val bytes = archive.getInputStream(entry).use { it.readNBytes(remaining + 1) }
                remaining -= bytes.size
                require(remaining >= 0 && parts.put(entry.name, bytes) == null)
            }
        }
        require("[Content_Types].xml" in parts)
        val main = parts.getValue("word/document.xml")
        val mappings = readMappings(allowedFields, main)
        val parser = DocumentBuilderFactory.newDefaultInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
            setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
        }.newDocumentBuilder()
        val matchedMappings = mutableSetOf<Mapping>()
        val documents = parts.filterKeys(documentPart::matches).mapValues { (name, bytes) ->
            val dom = parser.parse(bytes.inputStream())
            val paragraphs = dom.getElementsByTagNameNS(WORD, "p")
            val blanks = if (name == "word/document.xml") mappings.blank.map { mapping ->
                val target = paragraphs.item(mapping.index) as? Element ?: error("Missing field paragraph")
                require(target.parentNode.namespaceURI == WORD && target.parentNode.localName == "tc" &&
                    target.getElementsByTagNameNS(WORD, "t").length == 0)
                Blank(target, mapping)
            } else emptyList()
            val fills = (0 until paragraphs.length).mapNotNull { index ->
                val paragraph = paragraphs.item(index) as Element
                val spans = paragraph.getElementsByTagNameNS(WORD, "t")
                val texts = (0 until spans.length).map { spans.item(it) as Element }
                    .filter { enclosingParagraph(it) === paragraph }
                val plain = texts.joinToString("") { it.textContent }
                val replacements = fieldMarker.findAll(plain).mapNotNull { match ->
                    val field = match.groupValues[1]
                    if (field in allowedFields) Replacement(field, match.range.first, match.range.last + 1) else null
                }.toMutableList()
                for (mapping in mappings.text) {
                    if (!plain.contains(mapping.context)) continue
                    val matches = Regex.fromLiteral(mapping.placeholder).findAll(plain).toList()
                    if (matches.isNotEmpty()) require(matches.size == 1 && matchedMappings.add(mapping))
                    for (match in matches) {
                        replacements.add(Replacement(mapping.field, match.range.first, match.range.last + 1))
                    }
                }
                val ordered = replacements.sortedBy { it.start }
                require(ordered.zipWithNext().none { (first, next) -> first.end > next.start })
                if (ordered.isEmpty()) null else Paragraph(texts, ordered)
            }
            DocumentPart(dom, fills, blanks)
        }
        require(matchedMappings.size == mappings.text.size)
        val fields = documents.values.flatMap { part ->
            part.paragraphs.flatMap { it.replacements.map(Replacement::field) } + part.blanks.map { it.mapping.field }
        }.toSet()
        require(fields.isNotEmpty())
        return Draft(fields) { values ->
            // Only fill spans in the copy. Pass all other DOCX parts through unchanged.
            val spellout by lazy { RuleBasedNumberFormat(russian, RuleBasedNumberFormat.SPELLOUT) }
            for ((name, part) in documents) {
                val (dom, fills, blanks) = part
                val blankValues = blanks.mapNotNull { blank ->
                    values[blank.mapping.field]?.takeIf(String::isNotBlank)?.let { blank to it }
                }
                if (blankValues.isEmpty() && fills.none { p -> p.replacements.any { values[it.field]?.isNotBlank() == true } }) continue
                for (paragraph in fills) fill(paragraph, values)
                for ((blank, value) in blankValues) {
                    val mapping = blank.mapping
                    val formatted = when (mapping.format) {
                        Format.TEXT -> value
                        Format.DAY -> LocalDate.parse(value, contractDateFormat).dayOfMonth.toString()
                        Format.MONTH -> DateTimeFormatter.ofPattern("d MMMM", russian)
                            .format(LocalDate.parse(value, contractDateFormat)).substringAfter(' ')
                        Format.YEAR_SUFFIX -> {
                            val year = LocalDate.parse(value, contractDateFormat).year
                            if (year !in 2000..2099) fail("Год договора должен начинаться с 20, как указано в бланке")
                            (year % 100).toString().padStart(2, '0')
                        }
                        Format.WORDS -> spellout.format(value.filterNot(Char::isWhitespace).toLong())
                        Format.KOPECKS -> "00"
                    }
                    addText(blank.paragraph, mapping.prefix + formatted + mapping.suffix)
                }
                val output = ByteArrayOutputStream()
                TransformerFactory.newDefaultInstance().newTransformer().transform(DOMSource(dom), StreamResult(output))
                parts[name] = output.toByteArray()
            }
            val output = ByteArrayOutputStream()
            ZipOutputStream(output).use { archive ->
                for ((name, bytes) in parts) {
                    archive.putNextEntry(ZipEntry(name))
                    archive.write(bytes)
                    archive.closeEntry()
                }
            }
            output.toByteArray()
        }
    }

    private fun readMappings(allowedFields: Set<String>, document: ByteArray): Mappings {
        if (!Files.isRegularFile(fieldMap)) return Mappings(emptyList(), emptyList())
        require(Files.size(fieldMap) <= 64 * 1024)
        val entries = Files.newInputStream(fieldMap).use { json.readTree(it) }
        if (entries.isObject) {
            val hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(document))
            require(entries.str("documentSha256").equals(hash, ignoreCase = true))
            val blanks = entries.path("blankFields")
            require(blanks.isArray)
            val mapped = blanks.map { entry ->
                val field = entry.str("field")
                val index = entry.path("paragraph").asInt(-1)
                val format = Format.valueOf(entry.str("format").ifBlank { "TEXT" })
                require(field in allowedFields && index >= 0)
                BlankMapping(field, index, format, entry.path("prefix").asText(""), entry.path("suffix").asText(""))
            }
            require(mapped.distinctBy { it.index }.size == mapped.size)
            return Mappings(emptyList(), mapped)
        }
        require(entries.isArray)
        val text = entries.map { entry ->
            val field = entry.str("field")
            val placeholder = entry.path("placeholder").asText("")
            val context = entry.path("context").asText("")
            require(field in allowedFields && placeholder.isNotEmpty() && context.isNotBlank())
            Mapping(field, placeholder, context)
        }
        return Mappings(text, emptyList())
    }

    private fun addText(paragraph: Element, value: String) {
        val dom = paragraph.ownerDocument
        val run = dom.createElementNS(WORD, "w:r")
        val text = dom.createElementNS(WORD, "w:t")
        text.textContent = value
        run.appendChild(text)
        paragraph.appendChild(run)
    }

    private fun enclosingParagraph(span: Element): Node? {
        var node = span.parentNode
        while (node != null && !(node.namespaceURI == WORD && node.localName == "p")) node = node.parentNode
        return node
    }

    private fun fill(paragraph: Paragraph, values: Map<String, String>) {
        var offset = 0
        val starts = paragraph.spans.map { span -> offset.also { offset += span.textContent.length } }
        val ends = starts.zip(paragraph.spans) { start, span -> start + span.textContent.length }
        for ((field, start, end) in paragraph.replacements.asReversed()) {
            val value = values[field]?.takeIf { it.isNotBlank() } ?: continue
            for ((index, span) in paragraph.spans.withIndex()) {
                val left = starts[index]
                val right = ends[index]
                if (left >= end || right <= start || left == right) continue
                val current = span.textContent
                val before = current.substring(0, maxOf(0, start - left))
                val after = current.substring(minOf(end, right) - left)
                span.textContent = before + (if (left <= start) value else "") + after
                if (span.textContent.startsWith(' ') || span.textContent.endsWith(' ')) {
                    span.setAttributeNS(XMLConstants.XML_NS_URI, "xml:space", "preserve")
                }
            }
        }
    }
}
