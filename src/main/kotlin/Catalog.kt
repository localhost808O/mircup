package ru.micrup

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.time.YearMonth
import kotlin.math.abs

typealias Row = Map<String, Any?>
val json = ObjectMapper()
fun parse(raw: Any?) = json.readTree(raw?.toString() ?: "{}") as ObjectNode
fun JsonNode.str(key: String) = path(key).asText("").trim()
fun fail(reason: String, status: Int = 422): Nothing =
    throw ResponseStatusException(HttpStatus.valueOf(status), reason)

val kinds = listOf("Веб-сервис", "Telegram-бот", "Приложение")
private val required = listOf("name", "type", "description", "stack", "month", "assets", "reason", "support")

fun checkedDraft(input: JsonNode, publish: Boolean): ObjectNode {
    val doc = json.createObjectNode()
    for (field in required + "details") {
        val value = input.str(field)
        if (value.length > when(field) { "name" -> 48; "stack" -> 120; "description" -> 250; else -> 800 })
            fail("Слишком длинное значение поля $field")
        if (publish && field in required && value.isBlank()) fail("Заполните обязательные поля")
        if (publish && field != "details" && Regex("(@|https?://|t\\.me/)", RegexOption.IGNORE_CASE).containsMatchIn(value))
            fail("Укажите контакт только в настройках профиля")
        doc.put(field, value)
    }
    for (field in listOf("price", "hours", "clients", "revenue", "cost")) {
        val number = input.str(field).takeIf { it.isNotEmpty() }?.toLongOrNull()
        if (number == null) {
            if (input.str(field).isNotBlank() || publish && field !in listOf("cost","hours")) fail("Проверьте показатели")
            doc.putNull(field)
        } else {
            if (number !in 0L..999999999999L || field == "hours" && number > 168 ||
                publish && field == "price" && number == 0L) fail("Проверьте цену, часы и показатели")
            doc.put(field, number)
        }
    }
    if (publish && (doc.str("type") !in kinds || runCatching { YearMonth.parse(doc.str("month")) < YearMonth.now() }.getOrDefault(false).not()))
        fail("Выберите тип проекта и завершённый отчётный месяц")
    for (field in listOf("image","proof")) {
        val data = input.str(field)
        if (data.isEmpty()) continue
        if (data.length > 650000 || !data.startsWith("data:image/jpeg;base64,")) fail("Нужен снимок JPEG до 470 КБ")
        val bytes = runCatching { java.util.Base64.getDecoder().decode(data.substringAfter(',')) }
            .getOrNull() ?: fail("Повреждённое изображение")
        val clean = runCatching {
            javax.imageio.ImageIO.createImageInputStream(bytes.inputStream()).use { stream ->
                val reader = javax.imageio.ImageIO.getImageReadersByFormatName("jpeg").next()
                try {
                    reader.input = stream
                    require(reader.getWidth(0) in 1..1600 && reader.getHeight(0) in 1..1600)
                    val out = java.io.ByteArrayOutputStream()
                    require(javax.imageio.ImageIO.write(reader.read(0),"jpeg",out))
                    java.util.Base64.getEncoder().encodeToString(out.toByteArray())
                } finally { reader.dispose() }
            }
        }.getOrNull() ?: fail("Не удалось прочитать изображение")
        if (clean.length>640000) fail("Загрузите снимок меньшего размера")
        doc.put(field,"data:image/jpeg;base64,$clean")
    }
    doc.put("color","teal").put("icon","custom")
    return doc
}

fun JsonNode.stack() = str("stack").lowercase().split(',').map { it.trim() }.filter { it.isNotBlank() }.toSet()

fun matches(p: JsonNode, f: JsonNode): Boolean {
    val query = f.str("q").lowercase()
    if (query !in listOf("name","stack","description").joinToString(" ") { p.str(it).lowercase() }) return false
    val types = f.str("type").split(",").filter { it in kinds }
    if (types.isNotEmpty() && p.str("type") !in types) return false
    if (f.stack().isNotEmpty() && f.stack().intersect(p.stack()).isEmpty()) return false
    for ((key, field) in mapOf("min" to "price", "max" to "price", "hours" to "hours", "revenue" to "revenue")) {
        val bound = f.str(key).toLongOrNull() ?: continue
        val number = p.str(field).toLongOrNull() ?: return false
        if (if (key == "min" || key == "revenue") number < bound else number > bound) return false
    }
    return true
}

fun recommendations(all: List<ObjectNode>, filtered: List<ObjectNode>, ids: List<String>, uid: String): List<ObjectNode> {
    val lookup = all.associateBy { it.str("id") }
    val recent = ids.distinct().mapNotNull { lookup[it] }.take(20)
    val available = filtered.filter { it.str("owner") != uid && it !in recent }
    if (recent.size < 3) return available
    return available.map { item ->
        val sameType = recent.count { it.str("type") == item.str("type") }
        val stack = item.stack()
        val common = recent.flatMap { it.stack().intersect(stack) }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        val score = sameType*3.0 + recent.sumOf { prev ->
            val prevStack = prev.stack()
            val price = prev.path("price").asDouble()
            val hours = item.str("hours").toIntOrNull()
            val other = prev.str("hours").toIntOrNull()
            val similarHours = hours != null && other != null && abs(hours-other) <= 2
            3.0 * stack.intersect(prevStack).size / stack.union(prevStack).size.coerceAtLeast(1) +
                (if (similarHours) 1 else 0) + (if (abs(item.path("price").asDouble() - price) <= price * .25) 1 else 0)
        }
        item.put("why", when {
            common != null -> "Знакомый стек · " + item.str("stack").split(",").first { it.trim().lowercase() == common }.trim()
            sameType > 0 -> "Вы смотрели похожие проекты"
            score > 0 -> "Похожая цена или нагрузка"
            else -> "Новое в каталоге"
        })
        item to score / recent.size
    }.sortedByDescending { it.second }.map { it.first }
}
