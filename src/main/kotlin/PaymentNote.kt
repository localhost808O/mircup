package ru.micrup

import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType0Font
import java.awt.Color
import java.io.ByteArrayOutputStream
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A private note made by the buyer. It never changes ownership or grants a subscription. */
data class PaymentNote(
    val id: String, val timestamp: Long, val projectId: String, val project: String,
    val price: Long, val buyer: String, val seller: String, val assets: String
) {
    fun render(): ByteArray = PDDocument().use { document ->
        val title = "Отметка покупателя об оплате"
        document.documentInformation.title = title
        val font = PaymentNote::class.java.getResourceAsStream("/fonts/DejaVuSans.ttf")!!.use {
            PDType0Font.load(document,it)
        }
        val ink = Color(24,33,49)
        val blue = Color(12,86,199)
        val muted = Color(78,93,115)
        val date = DateTimeFormatter.ofPattern("dd.MM.yyyy   HH:mm 'UTC'").withZone(ZoneOffset.UTC)
            .format(Instant.ofEpochMilli(timestamp))
        val priceText = NumberFormat.getIntegerInstance(Locale.forLanguageTag("ru-RU")).format(price) + " ₽"
        fun width(text: String, size: Float) = font.getStringWidth(text)*size/1000f

        // Normalize user input before embedding it. Wrap even an unbroken domain or identifier.
        fun wrap(value: String, size: Float, max: Float): List<String> {
            val result = mutableListOf<String>()
            var line = ""
            val normalized = value.replace(Regex("[\\p{C}\\s\\p{Z}]+")," ").trim()
            for (word in normalized.split(' ')) {
                val safe = buildString {
                    word.codePoints().forEach { cp ->
                        val ch = String(Character.toChars(cp))
                        append(try { font.encode(ch); ch } catch (_: IllegalArgumentException) { "?" })
                    }
                }
                if (line.isNotEmpty() && width("$line $safe",size)>max) {
                    result.add(line)
                    line = ""
                }
                if (line.isNotEmpty()) line += " "
                safe.codePoints().forEach { cp ->
                    val ch = String(Character.toChars(cp))
                    if (width(line+ch,size)>max) {
                        result.add(line)
                        line = ""
                    }
                    line += ch
                }
            }
            result.add(line)
            return result
        }

        lateinit var stream: PDPageContentStream
        fun label(x: Float,y: Float,text: String,size: Float,color: Color = ink) {
            stream.beginText()
            stream.setFont(font,size)
            stream.setNonStrokingColor(color)
            stream.newLineAtOffset(x,PDRectangle.A4.height-y)
            stream.showText(text)
            stream.endText()
        }
        fun box(x: Float,y: Float,w: Float,height: Float,color: Color) {
            stream.setNonStrokingColor(color)
            stream.addRect(x,PDRectangle.A4.height-y-height,w,height)
            stream.fill()
        }
        fun startPage() {
            val page = PDPage(PDRectangle.A4)
            document.addPage(page)
            stream = PDPageContentStream(document,page)
            label(44f,56f,"Micrup",19f,blue)
            label(387f,55f,"ЛИЧНЫЕ ДОКУМЕНТЫ",10f,muted)
            box(44f,73f,507f,1f,Color(217,225,238))
            box(44f,774f,507f,1f,Color(217,225,238))
            label(44f,798f,"Документ № $id",9f,muted)
            label(506f,798f,"Стр. "+document.numberOfPages,9f,muted)
        }
        startPage()
        label(44f,119f,title,24f)
        label(44f,147f,"Дата отметки   $date",11f,muted)
        box(44f,172f,507f,75f,Color(234,243,255))
        box(44f,172f,3f,75f,blue)
        label(59f,195f,"Покупатель сообщил, что полностью оплатил проект вне Micrup.",11.5f)
        label(59f,215f,"Micrup не проверял перевод. Продавец не подтверждал получение",11f,muted)
        label(59f,231f,"денег в этом документе. Банковскую квитанцию он не заменяет.",11f,muted)
        var y = 282f
        fun row(key: String,value: String) {
            label(44f,y,key,11f,muted)
            for (line in wrap(value,12f,342f)) {
                label(201f,y,line,12f)
                y += 17f
            }
            y += 12f
        }
        row("Проект",project)
        row("Код объявления",projectId)
        row("Покупатель",buyer)
        row("Продавец",seller)
        row("Цена в объявлении",priceText)
        y += 3f
        label(44f,y,"Фактическая сумма и дата банковского перевода не указаны.",10.5f,muted)
        y += 35f
        label(44f,y,"Состав проекта по объявлению",15f)
        y += 24f
        for (line in wrap(assets,11f,505f)) {
            if (y>748f) {
                stream.close()
                startPage()
                label(44f,112f,"Состав проекта · продолжение",15f)
                y = 139f
            }
            label(44f,y,line,11f)
            y += 16f
        }
        stream.close()
        ByteArrayOutputStream().use { out -> document.save(out);out.toByteArray() }
    }
}
