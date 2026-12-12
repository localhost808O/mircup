package ru.micrup

import com.fasterxml.jackson.databind.node.ObjectNode
import jakarta.annotation.PostConstruct
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.io.ClassPathResource
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.bind.annotation.*
import org.springframework.web.server.ResponseStatusException
import org.springframework.http.ResponseEntity
import org.springframework.http.MediaType
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

private fun newId() = UUID.randomUUID().toString()
private fun now() = System.currentTimeMillis()
private fun secret(password: String, salt: String): String {
    val spec = PBEKeySpec(password.toCharArray(), salt.toByteArray(), 600000, 256)
    return Base64.getEncoder().encodeToString(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded)
}

@RestController
@RequestMapping("/api/v1")
class Api(private val db: JdbcTemplate, private val tx: TransactionTemplate, private val contract: ContractTemplate) {
    private data class ContractField(val label: String, val max: Int, val type: String = "text")
    private data class ContractFile(val bytes: ByteArray, val expiresAt: Long)

    private val contractFields = linkedMapOf(
        "seller_name" to ContractField("Правообладатель",180),
        "buyer_name" to ContractField("Приобретатель",180),
        "seller_details" to ContractField("Реквизиты правообладателя",800,"textarea"),
        "buyer_details" to ContractField("Реквизиты приобретателя",800,"textarea"),
        "seller_address" to ContractField("Адрес правообладателя для уведомлений",220),
        "buyer_address" to ContractField("Адрес приобретателя для уведомлений",220),
        "project_name" to ContractField("Название программы",180),
        "project_description" to ContractField("Описание программы",800,"textarea"),
        "price" to ContractField("Вознаграждение, ₽",12,"number"),
        "price_words" to ContractField("Вознаграждение прописью",200),
        "assets" to ContractField("Что передаётся",800,"textarea"),
        "payment_terms" to ContractField("Условия оплаты",800,"textarea"),
        "payment_days" to ContractField("Срок оплаты в рабочих днях",3,"number"),
        "payment_start" to ContractField("Со дня какого события отсчитывается срок оплаты",180),
        "transfer_date" to ContractField("Срок передачи",180),
        "transfer_days" to ContractField("Срок передачи материалов в рабочих днях",3,"number"),
        "contract_number" to ContractField("Номер договора",32),
        "contract_date" to ContractField("Дата договора",10,"date"),
        "contract_city" to ContractField("Место заключения договора",180),
        "seller_representative" to ContractField("Должность и ФИО представителя правообладателя",200),
        "buyer_representative" to ContractField("Должность и ФИО представителя приобретателя",200),
        "seller_authority" to ContractField("Основание полномочий представителя правообладателя",200),
        "buyer_authority" to ContractField("Основание полномочий представителя приобретателя",200)
    )

    @ModelAttribute
    fun noCache(response: HttpServletResponse) {
        response.setHeader("Cache-Control", "private, no-store")
    }

    private fun rows(sql: String, vararg args: Any?) = db.queryForList(sql, *args)
    private fun one(sql: String, vararg args: Any?) = rows(sql,*args).firstOrNull() ?: fail("Данные недоступны",404)
    private fun change(sql: String, vararg args: Any?) = db.update(sql,*args)
    private fun member(id: String) = one("select id,name,bio,contact,consent from members where id=?", id)
    private fun requireMod(uid: String) { if (uid != "mod") fail("Только для модератора",403) }
    private fun log(uid: String, pid: String?, kind: String, note: String = "") {
        change("insert into events values(?,?,?,?,?)",uid,pid,kind,now(),note.take(500))
    }

    @PostConstruct
    fun seed() {
        tx.executeWithoutResult {
            if (rows("select id from members where id='buyer'").isNotEmpty()) return@executeWithoutResult
            val users = mapOf("buyer" to "Анна Белова", "seller" to "Михаил Орлов", "mod" to "Модератор",
                "art" to "Артём Серов", "kat" to "Екатерина Волкова", "ivan" to "Иван Миронов")
            for ((id,name) in users)
                change("insert into members(id,name,contact,consent,bio) values(?,?,?,?,?)", id,name,"$id@example.com",true,
                    if (id=="mod") "" else "Разработчик небольших цифровых продуктов")
            val demo = ClassPathResource("demo.json").inputStream.use { json.readTree(it) }
            demo.forEachIndexed { index, p ->
                val owner = listOf("art","seller","kat","ivan")[index%4]
                change("insert into projects(id,owner,published,state,published_at,updated) values(?,?,?,'published',?,?)",
                    "demo$index",owner,p.toString(),now()-index*3600000,now())
            }
        }
    }

    @ExceptionHandler(ResponseStatusException::class)
    fun invalid(e: ResponseStatusException) = ResponseEntity.status(e.statusCode).body(mapOf("message" to e.reason))

    private fun sessionId(req: HttpServletRequest) = req.getSession(false)?.getAttribute("uid") as? String
    private fun signIn(req: HttpServletRequest, uid: String) {
        req.getSession(false)?.invalidate()
        req.session.apply {
            setAttribute("uid",uid)
            setAttribute("contracts", linkedMapOf<String, ContractFile>())
        }
    }

    @PostMapping("/auth")
    fun auth(@RequestBody b: ObjectNode, req: HttpServletRequest): Any {
        val mode = b.str("mode")
        if (mode == "logout") { req.getSession(false)?.invalidate(); return emptyMap<String,String>() }
        val uid = if (mode=="demo") {
            b.str("id").takeIf { it in listOf("buyer","seller","mod") } ?: fail("Нет такого демо-профиля")
        } else {
            val email = b.str("email").lowercase()
            val pass = b.path("password").asText()
            if (!email.matches(Regex("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) || email.length>180 || pass.length !in 8..128)
                fail("Проверьте почту и пароль (8–128 символов)")
            val user = rows("select id, secret from members where email=?",email).firstOrNull()
            if (mode=="register") {
                if (b.str("name").isEmpty() || b.str("name").length>60 || user!=null) fail("Проверьте имя и уникальность почты")
                val id = newId()
                change("insert into members(id,name,email,secret) values(?,?,?,?)",id,b.str("name"),email,secret(pass,id))
                id
            } else {
                val id = user?.get("id")?.toString() ?: fail("Почта или пароль неверны",401)
                if (!MessageDigest.isEqual(secret(pass,id).toByteArray(),user["secret"].toString().toByteArray()))
                    fail("Почта или пароль неверны",401)
                id
            }
        }
        signIn(req,uid)
        return member(uid)
    }

    private fun expiry(uid: String): Long =
        rows("select paid_at from orders where uid=? and state='paid' order by paid_at",uid)
            .fold(0L) { end, order -> maxOf(end,order["paid_at"] as Long)+30L*86400000 }

    private fun publicProject(r: Row, withImage: Boolean = false): ObjectNode {
        val p = parse(r["published"])
        if (withImage) p.put("publishedAt",r["published_at"] as Long)
        p.remove("details")
        p.remove("proof")
        if (!withImage) p.remove("image")
        return p.put("id",r["id"].toString()).put("owner",r["owner"].toString())
            .put("seller",r["name"].toString()).put("bio",r["bio"].toString())
            .put("hasContact",r["consent"]==true && r["contact"].toString().isNotBlank())
    }

    @GetMapping("/projects")
    fun catalog(@RequestParam f: Map<String,String>, req: HttpServletRequest): Any {
        val uid = sessionId(req).orEmpty()
        val all = rows("select p.id,p.owner,p.published,m.name,m.bio,m.contact,m.consent from projects p join members m on m.id=p.owner where published is not null order by published_at desc,p.id").map { publicProject(it) }
        val filters = json.valueToTree<ObjectNode>(f)
        val favorites = rows("select pid from favorites where uid=?",uid).map { it["pid"] }
        val history = rows("select pid,max(ts) from views_log where uid=? group by pid order by max(ts) desc limit 20",uid).map { it["pid"].toString() }
        var result = all.filter { matches(it,filters) }
        when(f["tab"]) {
            "saved" -> result = result.filter { it.str("id") in favorites }
            "personal" -> result = recommendations(all,result,history,uid)
        }
        result = when(f["sort"]) {
            "low" -> result.sortedBy { it.path("price").asLong() }
            "high" -> result.sortedByDescending { it.path("price").asLong() }
            "income" -> result.sortedByDescending { it.path("revenue").asLong() }
            else -> result
        }
        val me = if (uid.isNotBlank()) member(uid) + mapOf("until" to expiry(uid),
            "unread" to rows("select 1 from alerts a join searches s on s.id=a.search_id where uid=? and not seen",uid).size) else null
        return mapOf("items" to result,"me" to me,"favorites" to favorites,"history" to history.size,
            "stack" to all.flatMap { it.str("stack").split(",") }.map { it.trim() }.distinct().sorted())
    }

    @GetMapping("/account")
    fun account(req: HttpServletRequest): Any {
        val uid = sessionId(req) ?: fail("Войдите",401)
        val mod = uid=="mod"
        fun projects(sql: String,vararg args: Any?) = rows(sql,*args).map { row ->
            row + mapOf("doc" to parse(row["draft"] ?: row["published"])) - "draft" - "published"
        }
        return mapOf(
            "mine" to projects("select * from projects where owner=? order by updated desc",uid),
            "queue" to if (mod) projects("select * from projects where state='review' and owner<>?",uid) else emptyList(),
            "reports" to if (mod) rows("select * from events where kind='report' order by ts desc") else emptyList(),
            "orders" to rows("select * from orders where uid=? order by ts desc",uid),
            "searches" to rows("select * from searches where uid=?",uid),
            "alerts" to rows("select a.*,s.title from alerts a join searches s on a.search_id=s.id where s.uid=? order by ts desc",uid)
        )
    }

    @GetMapping("/projects/{id}")
    fun project(@PathVariable("id") id: String) = publicProject(one("select p.*,m.name,m.bio,m.contact,m.consent from projects p join members m on m.id=p.owner where p.id=? and published is not null",id),true)

    @GetMapping("/projects/{id}/contract")
    fun contractForm(@PathVariable("id") id: String, req: HttpServletRequest): Any {
        val uid = sessionId(req) ?: fail("Сначала войдите в профиль",401)
        val row = contractProject(id, uid)
        val listing = parse(row["published"])
        val template = contract.load(contractFields.keys)
        val defaults = mapOf(
            "seller_name" to row["name"].toString(), "buyer_name" to member(uid)["name"].toString(),
            "project_name" to listing.str("name"), "project_description" to listing.str("description"),
            "price" to listing.str("price"), "assets" to listing.str("assets")
        )
        return mapOf("publishedAt" to row["published_at"], "fields" to contractFields.filterKeys { it in template.fields }
            .map { (key, field) -> mapOf("key" to key, "label" to field.label, "type" to field.type,
                "max" to field.max, "value" to defaults[key].orEmpty()) })
    }

    @PostMapping("/projects/{id}/contract")
    fun createContract(@PathVariable("id") id: String, @RequestBody input: ObjectNode, req: HttpServletRequest): Any {
        val uid = sessionId(req) ?: fail("Сначала войдите в профиль",401)
        val row = contractProject(id, uid)
        if (row["published_at"] != input.path("publishedAt").asLong(-1))
            fail("Объявление изменилось. Откройте карточку заново и проверьте данные.",409)
        val template = contract.load(contractFields.keys)
        val values = template.fields.associateWith { key ->
            val field = contractFields.getValue(key)
            val raw = input.path("fields").str(key)
            if (raw.length > field.max || raw.any { it < ' ' && it !in "\t\r\n" || it in "\uFFFE\uFFFF" })
                fail("Проверьте поле «${field.label}»")
            if (raw.isBlank() && key in setOf("seller_name","buyer_name","project_name","price"))
                fail("Заполните поле «${field.label}»")
            when {
                raw.isBlank() -> ""
                field.type == "number" -> {
                    val number = raw.toLongOrNull()?.takeIf { it > 0 } ?: fail("Проверьте поле «${field.label}»")
                    NumberFormat.getIntegerInstance(Locale.forLanguageTag("ru-RU")).format(number)
                }
                field.type == "date" -> runCatching { LocalDate.parse(raw) }.getOrNull()
                    ?.format(DateTimeFormatter.ofPattern("dd.MM.uuuu")) ?: fail("Проверьте дату договора")
                else -> raw.replace(Regex("[\\r\\n\\t]+"), " ")
            }
        }
        val file = template.render(values)
        val key = newId()
        val files = contractFiles(req)
        synchronized(files) {
            files.entries.removeIf { it.value.expiresAt <= now() }
            if (files.size >= 3) files.remove(files.keys.first())
            files[key] = ContractFile(file, now() + 10 * 60_000)
        }
        return mapOf("id" to key)
    }

    @GetMapping("/contracts/{id}/file.docx")
    fun downloadContract(@PathVariable("id") id: String, req: HttpServletRequest): ResponseEntity<ByteArray> {
        sessionId(req) ?: fail("Сначала войдите в профиль",401)
        val files = contractFiles(req)
        val file = synchronized(files) {
            files.entries.removeIf { it.value.expiresAt <= now() }
            files[id]
        } ?: fail("Сформируйте договор заново",404)
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
            .header("Content-Disposition","attachment; filename=\"Micrup-contract.docx\"")
            .header("X-Content-Type-Options","nosniff")
            .body(file.bytes)
    }

    @Suppress("UNCHECKED_CAST")
    private fun contractFiles(req: HttpServletRequest): LinkedHashMap<String, ContractFile> =
        req.getSession(false)?.getAttribute("contracts") as? LinkedHashMap<String, ContractFile>
            ?: fail("Сначала войдите в профиль",401)

    private fun contractProject(id: String, uid: String): Row {
        val row = one("select p.owner,p.published,p.published_at,m.name from projects p join members m on m.id=p.owner where p.id=? and p.published is not null",id)
        if (row["owner"] == uid) fail("Договор может подготовить покупатель проекта",403)
        return row
    }

    @GetMapping("/documents")
    fun documents(req: HttpServletRequest): List<Row> {
        val uid = sessionId(req) ?: fail("Сначала войдите в профиль",401)
        return rows("select id,pid,title,price,created from buyer_documents where uid=? order by created desc",uid)
    }

    @PostMapping("/projects/{id}/documents")
    fun recordPayment(@PathVariable("id") id: String, @RequestBody input: ObjectNode, req: HttpServletRequest): Row {
        val uid = sessionId(req) ?: fail("Сначала войдите в профиль",401)
        return tx.execute {
            val row = one("select owner,published,published_at from projects where id=? and published is not null for update",id)
            val owner = row["owner"].toString()
            if (owner == uid) fail("Продавец не может отметить оплату своего проекта",403)
            val publishedAt = row["published_at"] as Long
            if (publishedAt != input.path("publishedAt").asLong(-1))
                fail("Объявление изменилось. Откройте карточку заново и проверьте цену.",409)
            val query = "select id,pid,title,price,created from buyer_documents where uid=? and pid=? and published_at=?"
            rows(query,uid,id,publishedAt).firstOrNull()?.let { return@execute it }
            val doc = parse(row["published"])
            val documentId = newId()
            val created = now()
            val pdf = PaymentNote(documentId,created,id,doc.str("name"),doc.path("price").asLong(),
                member(uid)["name"].toString(),member(owner)["name"].toString(),doc.str("assets")).render()
            change("insert into buyer_documents (id,uid,pid,published_at,title,price,created,pdf) values (?,?,?,?,?,?,?,?)",
                documentId,uid,id,publishedAt,doc.str("name"),doc.path("price").asLong(),created,Base64.getEncoder().encodeToString(pdf))
            one(query,uid,id,publishedAt)
        }!!
    }

    @GetMapping("/documents/{id}/file.pdf")
    fun download(@PathVariable("id") id: String, req: HttpServletRequest): ResponseEntity<ByteArray> {
        val uid = sessionId(req) ?: fail("Сначала войдите в профиль",401)
        val row = one("select id,pdf from buyer_documents where id=? and uid=?",id,uid)
        return ResponseEntity.ok().contentType(org.springframework.http.MediaType.APPLICATION_PDF)
            .header("Content-Disposition","attachment; filename=\"Micrup-${row["id"]}.pdf\"")
            .header("X-Content-Type-Options","nosniff")
            .body(Base64.getDecoder().decode(row["pdf"].toString()))
    }

    private fun notify(pid: String, owner: String, doc: ObjectNode) {
        for (s in rows("select * from searches where uid<>?",owner)) {
            if (expiry(s["uid"].toString())<=now() || !matches(doc,parse(s["filters"]))) continue
            if (rows("select 1 from alerts where pid=? and search_id=?",pid,s["id"]).isEmpty())
                change("insert into alerts(pid,search_id,ts) values(?,?,?)",pid,s["id"],now())
        }
    }

    @PostMapping("/{action}")
    fun action(@PathVariable("action") action: String, @RequestBody b: ObjectNode, req: HttpServletRequest): Any {
        val uid = sessionId(req) ?: fail("Войдите в профиль",401)
        val id = b.str("id")
        return tx.execute {
            one("select id from members where id=? for update",uid)
            val me = member(uid)
            val subscribed = expiry(uid)>now()
            fun active() = one("select * from projects where id=? and published is not null for update",id)
            when(action) {
                "profile" -> {
                    val contact = b.str("contact")
                    if (b.str("name").length !in 1..60 || b.str("bio").length>240 ||
                        Regex("(@|https?://|t\\.me/)", RegexOption.IGNORE_CASE).containsMatchIn(b.str("name")+b.str("bio"))) fail("Проверьте имя и описание. Для связи есть отдельное поле")
                    if (contact.isNotEmpty() && (contact.length>150 || !contact.matches(Regex("(@[a-zA-Z0-9_]{5,32}|[^@\\s]+@[^@\\s]+\\.[^@\\s]+)"))))
                        fail("Введите email или @имя в Telegram")
                    change("update members set name=?,bio=?,contact=?,consent=? where id=?",b.str("name"),b.str("bio"),contact,b.path("consent").asBoolean() && contact.isNotBlank(),uid)
                }
                "favorite" -> {
                    change("delete from favorites where uid=? and pid=?",uid,id)
                    if (b.path("on").asBoolean()) { active(); change("insert into favorites values(?,?)",uid,id) }
                }
                "view" -> if (active()["owner"]!=uid) change("insert into views_log values(?,?,?)",uid,id,now())
                "clear" -> change("delete from views_log where uid=?",uid)
                "report" -> { active(); log(uid,id,"report",b.str("note")) }
                "contact" -> {
                    val p = active()
                    val seller = member(p["owner"].toString())
                    if (seller["consent"]!=true || seller["contact"].toString().isBlank()) fail("Контакт недоступен",404)
                    if (uid!=p["owner"] && !subscribed) fail("Нужна подписка",403)
                    log(uid,id,"contact")
                    return@execute mapOf("contact" to seller["contact"],"details" to parse(p["published"]).str("details"))
                }
                "search" -> {
                    if (!subscribed) fail("Нужна подписка",403)
                    if (b.str("title").length !in 1..80) fail("Укажите название поиска")
                    change("insert into searches values(?,?,?,?)",newId(),uid,b.str("title"),b.path("filters").toString())
                }
                "forget" -> change("delete from searches where id=? and uid=?",id,uid)
                "read" -> change("update alerts set seen=true where search_id in (select id from searches where uid=?)",uid)
                "order" -> {
                    if (id.length !in 8..60) fail("Неверный номер заказа")
                    val existing = rows("select * from orders where id=?",id).firstOrNull()
                    if (existing==null) change("insert into orders(id,uid,state,ts) values(?,?,'pending',?)",id,uid,now())
                    else if (existing["uid"]!=uid) fail("Заказ недоступен",403)
                }
                "simulate" -> {
                    // Local test provider only. No card data or real transfers.
                    val state = b.str("state")
                    val order = one("select * from orders where id=? and uid=? for update",id,uid)
                    if (state !in listOf("paid","cancelled","refunded")) fail("Неизвестный статус")
                    if (order["state"]!=state) {
                        if (order["state"]!=if (state=="refunded") "paid" else "pending") fail("Статус уже изменился",409)
                        change("update orders set state=?,paid_at=? where id=?",state,now(),id)
                        log(uid,null,state,id)
                    }
                }
                "draft","submit" -> {
                    val submit = action=="submit"
                    val doc = checkedDraft(b.path("doc"),submit)
                    if (submit && me["consent"]!=true) fail("Добавьте контакт и разрешите его показ в профиле")
                    val pid = id.ifEmpty { newId() }
                    if (id.isEmpty()) change("insert into projects(id,owner,updated) values(?,?,?)",pid,uid,now())
                    val project = one("select * from projects where id=? and owner=? for update",pid,uid)
                    if (project["revision"]!=b.path("revision").asInt()) fail("Версия изменилась. Откройте объявление заново",409)
                    change("update projects set draft=?,state=?,reason='',revision=revision+1,updated=? where id=?",
                        doc.toString(),if (submit) "review" else "draft",now(),pid)
                    return@execute mapOf("id" to pid)
                }
                "archive" -> {
                    change("update projects set draft=coalesce(draft,published),published=null,state='archive',revision=revision+1,reason=?,updated=? where id=? and owner=?",b.str("note"),now(),id,uid)
                }
                "approve","reject","hide" -> {
                    requireMod(uid)
                    val p = one("select * from projects where id=? and owner<>? for update",id,uid)
                    if (action!="hide" && (p["state"]!="review" || p["revision"]!=b.path("revision").asInt()))
                        fail("Объявление уже изменено",409)
                    if (action=="approve") {
                        val doc = parse(p["draft"])
                        val owner = p["owner"].toString()
                        if (member(owner)["consent"]!=true) fail("Продавец отозвал контакт")
                        change("update projects set published=draft,draft=null,state='published',revision=revision+1,published_at=?,updated=? where id=?",now(),now(),id)
                        if (p["published"]==null) notify(id,owner,doc)
                    } else {
                        if (b.str("note").isBlank()) fail("Укажите причину")
                        if (action=="hide") {
                            change("update projects set draft=coalesce(draft,published),published=null where id=?",id)
                            change("update events set kind='resolved' where pid=? and kind='report'",id)
                        }
                        change("update projects set state='rejected',reason=?,revision=revision+1,updated=? where id=?",b.str("note"),now(),id)
                    }
                    log(uid,id,action,b.str("note"))
                }
                "dismiss" -> {
                    requireMod(uid)
                    change("update events set kind='resolved' where pid=? and kind='report'",id)
                }
                else -> fail("Метод не найден",404)
            }
            mapOf("ok" to true)
        }!!
    }
}
