package cn.edu.haust.scraper.notices

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.Normalizer
import java.time.Year
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

object NoticeParser {
    const val PORTAL_ORIGIN = "https://i-haust-edu-cn-s.haust.edu.cn"
    const val PORTAL_REFERER = "https://i-haust-edu-cn-s.haust.edu.cn/main.html#/NewsCenter"
    const val COLUMN_SCHOOL = "remote-1120073"
    const val COLUMN_NEWS = "remote-1120074"
    const val JWC_LIST_DIRECT = "https://jwc.haust.edu.cn/tzgg.htm"
    const val JWC_LIST_WEBVPN = "https://jwc-haust-edu-cn-s.haust.edu.cn/tzgg.htm"

    private const val HAUST_SUFFIX = ".haust.edu.cn"
    // ECMAScript whitespace stays consistent across the JVM and Android ICU regex engines.
    private const val JS_SPACE = """\u0009-\u000d\u0020\u00a0\u1680\u2000-\u200a\u2028\u2029\u202f\u205f\u3000\ufeff"""
    private val spaces = Regex("[$JS_SPACE]+")
    private val titleNoise = Regex("""[\p{P}$JS_SPACE\u200b-\u200d]+""")
    private val webVpnHost = Regex("""[a-z0-9-]+-haust-edu-cn-s\.haust\.edu\.cn""")
    private val digits = Regex("[0-9]+")
    private val infoPath = Regex("""/info/([0-9]+)/([0-9]+)\.htm""", RegexOption.IGNORE_CASE)
    private val listArticlePath = Regex("""/info/[0-9]+/([0-9]+)\.htm$""", RegexOption.IGNORE_CASE)
    private val articlePath = Regex("""/([0-9]+)\.s?html?$""", RegexOption.IGNORE_CASE)
    private val fullDate = Regex(
        """(?<![a-zA-Z0-9_])(20[0-9]{2})(?:[-/.]|[$JS_SPACE]*年[$JS_SPACE]*)([0-9]{1,2})(?:[-/.]|[$JS_SPACE]*月[$JS_SPACE]*)([0-9]{1,2})(?![0-9])""",
    )
    private val shortDate = Regex("""(?:^|[^0-9./-])([0-9]{1,2})-([0-9]{1,2})(?![0-9./-])""")
    private val listChrome = Regex(
        """(?:^|[${JS_SPACE}_-])(?:header|nav|navbar|subnav|menu|menubar|dropdown|footer|topbar|banner|breadcrumb)(?:[${JS_SPACE}_-]|[0-9]|$)""",
        RegexOption.IGNORE_CASE,
    )
    private val bodyChrome = Regex(
        """(?:^|[${JS_SPACE}_-])(?:header|nav|footer|banner|slider|swiper|carousel|logo|ewm|qrcode)(?:[${JS_SPACE}_-]|[0-9]|$)""",
        RegexOption.IGNORE_CASE,
    )
    private val loginHost = Regex("""^(?:cas|sso|passport[0-9]*)(?:[.-]|$)""")
    private val vpnLanding = Regex("""^/(?:portal(?:[/.-]|$)|$)""", RegexOption.IGNORE_CASE)
    private val loginPath = Regex("""/(?:login(?:Ext)?|cas|auth\.htm)(?:[/._-]|$)""", RegexOption.IGNORE_CASE)
    private val leadingLogin = Regex("""^(?:请先登录|登录后查看|统一身份认证|VPN[$JS_SPACE]*登录)""")
    private val portalAuthMessage = Regex("请先登录|未登录|登录已过期")
    private val titleSuffix = Regex(
        """[$JS_SPACE]*[-–—_|｜][$JS_SPACE]*(?:河南科技大学.*|河科大.*|[^-_|｜]*新闻网|[^-_|｜]*教务处|[^-_|｜]*学院.*)$""",
    )
    private val genericTitle = Regex(
        """^(?:发布时间|发布日期|时间[：:]|日期[：:]|来源[：:]|作者[：:]|点击[：:]|浏览[：:]|编辑[：:]|当前位置|您当前的位置|首页[$JS_SPACE]*(?:>|»|/|-)|系统提示|首页$|网站首页$|校园新闻$|全校通知$|通知公告$|新闻中心$|正文$|文章详情$|河南科技大学(?:[^0-9]{0,24}(?:学院|新闻网|教务处|官网))?$)""",
    )
    private val decorativeLabel = Regex("logo|banner|carousel|swiper|轮播|校徽|二维码|qrcode", RegexOption.IGNORE_CASE)
    private val decorativeToken = Regex(
        """(?:^|[${JS_SPACE}_-])(?:icon|ewm|spacer)(?:[${JS_SPACE}_-]|$)""", RegexOption.IGNORE_CASE,
    )
    private val imageSize = Regex("""[$JS_SPACE]*([0-9]+)(?:px)?[$JS_SPACE]*""", RegexOption.IGNORE_CASE)
    private val styleWidth = Regex("""(?:^|;)[$JS_SPACE]*width[$JS_SPACE]*:[$JS_SPACE]*([0-9]+px)""", RegexOption.IGNORE_CASE)
    private val styleHeight = Regex("""(?:^|;)[$JS_SPACE]*height[$JS_SPACE]*:[$JS_SPACE]*([0-9]+px)""", RegexOption.IGNORE_CASE)
    private val uploadImagePath = Regex("""/(?:_upload|__local|system/_content|ueditor|uploads?|attachments?)/""")
    private val decorativeImagePath = Regex(
        """/(?:images?|img|assets|dfiles)(?:/[^/]+)*/(?:logo|banner|top|head|foot|icon|bg|ewm|qr[-_]?code|xiaohui|pic[0-9]*banner|slide|carousel|nav|menu|blank|spacer|transparent|pixel)|/(?:logo|favicon|banner|carousel|xiaohui|qr[-_]?code|spacer|transparent|blank|pixel)(?:[-_.0-9/]|$)""",
    )
    private val filePath = Regex("""\.(?:pdf|docx?|xlsx?|pptx?|zip|rar|7z|wps)$""", RegexOption.IGNORE_CASE)
    private val attachmentPath = Regex("""/download\.jsp$|/(?:attachments?|_upload)/""", RegexOption.IGNORE_CASE)
    private val imagePath = Regex("""\.(?:png|jpe?g|gif|webp|svg|bmp|ico|avif)$""", RegexOption.IGNORE_CASE)
    private val rawIdHost = Regex("""^https?://[^/]+""")
    private val rawIdNoise = Regex("[^a-zA-Z0-9_-]")
    private val bodySpaces = Regex("""[ \t\u00a0]+""")

    private val blockTags = setOf("br", "p", "div", "li", "h1", "h2", "h3", "h4", "h5", "h6", "tr", "table", "section", "article")
    private val ignoredTags = setOf("script", "style", "noscript", "template")
    private val chromeTags = setOf("header", "nav", "footer", "aside")
    private val chromeRoles = setOf("navigation", "banner", "contentinfo")
    private val documentBoundaries = setOf("body", "html", "#root")
    private val bodyBoundaries = documentBoundaries + "main"
    private val dateBoundaries = bodyBoundaries + setOf("ul", "ol", "table")
    private val headingTags = setOf("h1", "h2", "h3")
    private val headingClasses = setOf("tit", "title", "article-title", "news_title", "bt", "biaoti")
    private val articleClasses = listOf("v_news_content", "article-content", "news_con", "wp_articlecontent")
    private val imageAttributes = listOf("data-src", "data-original", "data-lazy-src", "src")

    fun portalColumnUrl(columnId: String, pageNo: Int = 1, pageSize: Int = 20): String =
        "$PORTAL_ORIGIN/portal-api/v3/cms/content/getColumncontents?kw=" +
            "&columnId=" + URLEncoder.encode(columnId, "UTF-8") + "&pageNo=$pageNo&pageSize=$pageSize" +
            "&loadContent=false&loadPicContents=true&sf_request_type=ajax"

    fun toWebVpnUrl(url: String): String {
        val input = url.trim()
        val parsed = parseUrl(input) ?: return input
        val host = parsed.host ?: return parsed.toASCIIString()
        return when {
            webVpnHost.matches(host) -> withOrigin(parsed, "https", host).toASCIIString()
            host.endsWith(HAUST_SUFFIX) && host != "cas.haust.edu.cn" && host != "vpn.haust.edu.cn" ->
                withOrigin(parsed, "https", host.replace('.', '-') + "-s.haust.edu.cn").toASCIIString()
            else -> parsed.toASCIIString()
        }
    }

    fun parsePortalColumnJson(rawJson: String, sourceKind: NoticeSourceKind, sourceName: String): List<NoticeListItem> {
        val root = Json.parseToJsonElement(rawJson) as? JsonObject
            ?: throw IllegalArgumentException("Unexpected portal list")
        val authCode = listOf("code", "status").any { key ->
            root.string(key).toDoubleOrNull() in listOf(302.0, 401.0)
        }
        val message = (root["message"] as? JsonPrimitive)?.contentOrNull ?: root.string("msg")
        require(!authCode && !portalAuthMessage.containsMatchIn(message)) { "Portal authentication required" }
        val rows = (root["data"] as? JsonObject)?.get("allContents") as? JsonArray
            ?: throw IllegalArgumentException("Unexpected portal list")
        val sourceId = sourceKind.name.lowercase()
        val column = if (sourceKind == NoticeSourceKind.NEWS) COLUMN_NEWS else COLUMN_SCHOOL
        val base = parseUrl(portalColumnUrl(column))
        val items = rows.mapNotNull { row ->
            val entry = row as? JsonObject ?: return@mapNotNull null
            val title = space(entry.string("title"))
            if (title.isEmpty()) return@mapNotNull null
            val date = entry.string("releaseStartTime").ifEmpty { entry.string("createTime") }
            listItem(sourceKind, sourceId, sourceName, entry.string("id"), title, noticeDate(date),
                asHttpsUrl(entry.string("url"), base))
        }
        require(rows.isEmpty() || items.isNotEmpty()) { "Unexpected portal items" }
        return items
    }

    fun parseJwcListHtml(html: String, baseUrl: String): List<NoticeListItem> = parseVsbList(html, baseUrl, null)

    fun parseCollegeListHtml(html: String, baseUrl: String, college: CollegeSource): List<NoticeListItem> =
        parseVsbList(html, baseUrl, college)

    private fun parseVsbList(html: String, baseUrl: String, college: CollegeSource?): List<NoticeListItem> {
        val base = parseUrl(baseUrl)
        val document = parseHtml(html)
        if (isLoginPage(document, base)) return emptyList()
        val sourceKind = if (college == null) NoticeSourceKind.JWC else NoticeSourceKind.COLLEGE
        val sourceId = college?.id ?: "jwc"
        val sourceName = college?.shortName ?: "教务处"
        val items = linkedMapOf<String, NoticeListItem>()
        for (link in document.select("a[href]")) {
            val url = asHttpsUrl(link.attr("href"), base) ?: continue
            if (isInsideListChrome(link)) continue
            val id = url.queryParameter("wbnewsid").ifEmpty {
                if (college == null) "" else listArticlePath.find(url.rawPath)?.groupValues?.get(1).orEmpty()
            }
            val title = space(link.attr("title")).ifEmpty { space(textOf(link)) }
            if (!digits.matches(id) || title.length < 4 || id in items) continue
            items[id] = listItem(sourceKind, sourceId, sourceName, id, title, readListDate(link, college != null), url)
        }
        return items.values.toList()
    }

    fun parseNoticeBodyHtml(
        html: String,
        baseUrl: String,
        fallbackTitle: String = "",
        fallbackDate: String = "",
        sourceName: String = "",
    ): NoticeBody {
        val fallback = NoticeBody(fallbackTitle, fallbackDate, sourceName, emptyList(), originalUrl = baseUrl)
        val base = parseUrl(baseUrl)
        val document = parseHtml(html)
        val nodes = bodyElements(document).toList()
        if (isLoginPage(nodes, base)) return fallback

        val candidates = buildSet {
            addAll(nodes.filter { it.id().startsWith("vsb_content", ignoreCase = true) })
            for (name in articleClasses) addAll(nodes.filter { it.hasExactClass(name) })
            addAll(nodes.filter { it.normalName() == "article" })
            addAll(nodes.filter(::isArticleForm))
        }
        val containers = candidates.filter { candidate -> bodyElements(candidate).none { it in candidates } }
        val expected = compactTitle(fallbackTitle)
        fun matchesTitle(title: String): Boolean {
            val actual = compactTitle(title)
            return actual.isNotEmpty() && expected.isNotEmpty() && (actual == expected ||
                minOf(actual.length, expected.length) >= 6 && (actual in expected || expected in actual))
        }
        fun usableTitle(title: String): Boolean =
            compactTitle(title).isNotEmpty() && (matchesTitle(title) || !genericTitle.containsMatchIn(title))

        val documentTitle = space(textOf(nodes.firstOrNull { it.normalName() == "title" }, body = true))
        val pageTitle = if (matchesTitle(documentTitle)) documentTitle else documentTitle.replace(titleSuffix, "")
        val singleArticle = containers.size == 1
        val articleId = base?.queryParameter("wbnewsid")?.ifEmpty {
            articlePath.find(base.rawPath.orEmpty())?.groupValues?.get(1) ?: base.queryParameter("id")
        }.orEmpty()
        val articleUrl = digits.matches(articleId)

        for (content in containers) {
            val local = findHeadings(content)
            val headings = (relatedHeadings(content, candidates) + local)
                .map { it to space(textOf(it, body = true)) }
                .filter { usableTitle(it.second) }
            val matched = headings.firstOrNull { matchesTitle(it.second) }
            val headline = matched ?: headings.firstOrNull()
            val title = when {
                matched != null -> matched.second
                singleArticle && matchesTitle(pageTitle) -> pageTitle
                headline != null -> headline.second
                singleArticle && usableTitle(pageTitle) -> pageTitle
                else -> ""
            }
            val urlIdentifiesArticle = singleArticle && articleUrl && (title.isEmpty() || expected.isEmpty())
            if (!matchesTitle(title) && !urlIdentifiesArticle && !(expected.isEmpty() && title.isNotEmpty())) continue

            val omit = headline?.first?.takeIf { it in local }
            val text = textOf(content, body = true, omit = omit).replace(bodySpaces, " ").trim()
            if (isArticleForm(content) && headline == null && text.isEmpty()) continue
            if (leadingLogin.containsMatchIn(text)) break

            val images = readImages(content, base)
            val attachments = readAttachments(content, containers, base)
            if (text.isEmpty() && images.isEmpty() && attachments.isEmpty()) continue
            val date = noticeDate(textOf(document.body(), body = true))
            return fallback.copy(
                title = title.ifEmpty { fallbackTitle },
                date = date.ifEmpty { fallbackDate },
                paragraphs = text.lineSequence().map(String::trim).filter(String::isNotEmpty).toList(),
                imageUrls = images,
                attachments = attachments,
            )
        }
        return fallback
    }

    fun sortAndDedupe(items: List<NoticeListItem>): List<NoticeListItem> {
        val sorted = items.sortedByDescending(NoticeListItem::date)
        val mirrors = sorted.filter {
            (it.sourceKind == NoticeSourceKind.SCHOOL || it.sourceKind == NoticeSourceKind.NEWS) && it.url.isNotEmpty()
        }.associate { it.title.replace(spaces, "") to it.url }
        val keys = mutableSetOf<String>()
        val titlesByDate = mutableSetOf<Pair<String, String>>()
        return buildList {
            for (item in sorted) {
                val title = compactTitle(item.title)
                val titleAndDate = title to item.date
                if (item.key in keys || title.isNotEmpty() && titleAndDate in titlesByDate) continue
                keys.add(item.key)
                if (title.isNotEmpty()) titlesByDate.add(titleAndDate)
                val mirror = if (item.sourceKind == NoticeSourceKind.JWC) mirrors[item.title.replace(spaces, "")] else null
                add(if (mirror != null && item.fallbackUrl.isEmpty()) item.copy(fallbackUrl = mirror) else item)
            }
        }
    }

    private fun parseHtml(html: String): Document =
        Jsoup.parse(html).apply { select("script, style, noscript, template").remove() }

    private fun isLoginPage(document: Element, url: URI?): Boolean = isLoginPage(document.select("input"), url)

    private fun isLoginPage(nodes: Iterable<Element>, url: URI?): Boolean {
        val host = url?.host.orEmpty()
        val path = url?.rawPath.orEmpty()
        return loginHost.containsMatchIn(host) || host == "vpn.haust.edu.cn" && vpnLanding.containsMatchIn(path) ||
            loginPath.containsMatchIn(path) || nodes.any {
                it.normalName() == "input" && it.attr("type").equals("password", ignoreCase = true)
            }
    }

    private fun isInsideListChrome(link: Element): Boolean =
        generateSequence(link) { it.parent() }
            .takeWhile { it.normalName() !in documentBoundaries }
            .any { it.normalName() in chromeTags || listChrome.containsMatchIn(it.id() + " " + it.className()) }

    private fun readListDate(link: Element, allowShort: Boolean): String {
        var fallback = ""
        for (row in generateSequence(link.parent()) { it.parent() }.take(4)) {
            if (row.normalName() in dateBoundaries) break
            val text = textOf(row)
            val date = noticeDate(text)
            if (date.isNotEmpty()) return date
            if (allowShort && fallback.isEmpty()) {
                val match = shortDate.find(text)
                if (match != null) fallback = formatDate(Year.now().toString(), match.groupValues[1], match.groupValues[2])
            }
            if (row.normalName() == "li" || row.normalName() == "tr") break
        }
        return fallback
    }

    private fun noticeDate(text: String): String {
        val match = fullDate.find(text) ?: return ""
        val (_, year, month, day) = match.groupValues
        return formatDate(year, month, day)
    }

    private fun formatDate(year: String, month: String, day: String): String =
        year + "-" + month.padStart(2, '0') + "-" + day.padStart(2, '0')

    private fun isBodyChrome(node: Element): Boolean =
        node.normalName() in chromeTags || node.attr("role") in chromeRoles || node.hasAttr("hidden") ||
            bodyChrome.containsMatchIn(node.className() + " " + node.id())

    private fun bodyElements(node: Element, forHeadings: Boolean = false): Sequence<Element> = sequence {
        for (child in node.children()) {
            val articleHeader = forHeadings && child.normalName() == "header" && node.normalName() == "article"
            if (isBodyChrome(child) && !articleHeader) continue
            yield(child)
            yieldAll(bodyElements(child, forHeadings))
        }
    }

    private fun textOf(node: Element?, body: Boolean = false, omit: Element? = null): String = buildString {
        fun appendText(element: Element) {
            if (element === omit || element.normalName() in ignoredTags || body && isBodyChrome(element)) return
            for (child in element.childNodes()) {
                when (child) {
                    is TextNode -> append(child.wholeText)
                    is Element -> appendText(child)
                }
            }
            if (element.normalName() in blockTags) append('\n')
        }
        if (node != null) appendText(node)
    }

    private fun isArticleForm(node: Element): Boolean =
        node.normalName() == "form" && node.attr("name") == "_newscontent_fromname"

    private fun Element.hasExactClass(name: String): Boolean = name in className().split(spaces)

    private fun isHeading(node: Element): Boolean =
        node.normalName() in headingTags || headingClasses.any { node.hasExactClass(it) }

    private fun findHeadings(node: Element): List<Element> =
        if (isHeading(node)) listOf(node) else bodyElements(node, forHeadings = true).filter(::isHeading).toList()

    private fun relatedHeadings(content: Element, candidates: Set<Element>): List<Element> = buildList {
        for (child in generateSequence(content) { it.parent() }.take(4)) {
            val parent = child.parent() ?: break
            if (parent.normalName() in bodyBoundaries) break
            for (sibling in generateSequence(child.previousElementSibling()) { it.previousElementSibling() }) {
                if (sibling.normalName() == "header" && parent.normalName() == "article") {
                    addAll(bodyElements(sibling).filter(::isHeading))
                    continue
                }
                if (isBodyChrome(sibling)) continue
                if (sibling in candidates || bodyElements(sibling).any { it in candidates }) break
                addAll(findHeadings(sibling))
            }
            if (isArticleForm(parent) || parent.normalName() == "article") break
        }
    }

    private fun readImages(content: Element, base: URI?): List<String> =
        bodyElements(content).filter { it.normalName() == "img" }.mapNotNull { image ->
            imageAttributes.firstNotNullOfOrNull { attribute ->
                asHttpsUrl(image.attr(attribute), base)?.takeUnless { isDecorativeImage(it, image) }?.toASCIIString()
            }
        }.distinct().toList()

    private fun isDecorativeImage(url: URI, image: Element? = null): Boolean {
        if (image != null) {
            val label = listOf("alt", "class", "id", "title").joinToString(" ") { image.attr(it) }
            if (decorativeLabel.containsMatchIn(label) || decorativeToken.containsMatchIn(label)) return true
            fun size(value: String): Double? = imageSize.matchEntire(value)?.groupValues?.get(1)?.toDoubleOrNull()
            val style = image.attr("style")
            val width = size(image.attr("width"))?.takeUnless { it == 0.0 }
                ?: size(styleWidth.find(style)?.groupValues?.get(1).orEmpty()) ?: Double.NaN
            val height = size(image.attr("height"))?.takeUnless { it == 0.0 }
                ?: size(styleHeight.find(style)?.groupValues?.get(1).orEmpty()) ?: Double.NaN
            if (width <= 2 || height <= 2 || width <= 32 && height <= 32) return true
        }
        val path = url.path.lowercase()
        return !uploadImagePath.containsMatchIn(path) && decorativeImagePath.containsMatchIn(path)
    }

    private fun readAttachments(content: Element, containers: List<Element>, base: URI?): List<NoticeAttachment> {
        val form = generateSequence(content.parent()) { it.parent() }.firstOrNull(::isArticleForm)
        val scope = form?.takeIf { bodyElements(it).count { node -> node in containers } == 1 } ?: content
        val attachments = linkedMapOf<String, NoticeAttachment>()
        for (link in bodyElements(scope).filter { it.normalName() == "a" }) {
            val url = asHttpsUrl(link.attr("href"), base) ?: continue
            val path = url.rawPath
            if (!filePath.containsMatchIn(path)) {
                if (!attachmentPath.containsMatchIn(path) || imagePath.containsMatchIn(path) ||
                    isDecorativeImage(url) || bodyElements(link).any { it.normalName() == "img" }
                ) continue
            }
            val address = url.toASCIIString()
            val name = space(textOf(link, body = true)).ifEmpty { link.attr("title").ifEmpty { "附件" } }
            attachments[address] = NoticeAttachment(name, address)
        }
        return attachments.values.toList()
    }

    private fun listItem(
        kind: NoticeSourceKind,
        sourceId: String,
        sourceName: String,
        rawId: String,
        title: String,
        date: String,
        url: URI?,
    ): NoticeListItem {
        val id = stableId(rawId, title, url)
        return NoticeListItem("$sourceId:$id", id, kind, sourceId, sourceName, title, date, url?.toASCIIString().orEmpty())
    }

    private fun stableId(rawId: String, title: String, url: URI?): String {
        if (url != null) {
            val info = infoPath.find(url.toASCIIString().substringBefore('#'))
            if (info != null) return info.groupValues[1] + "_" + info.groupValues[2]
            val newsId = url.queryParameter("wbnewsid")
            val treeId = url.queryParameter("wbtreeid")
            if (newsId.isNotEmpty()) return if (treeId.isEmpty()) newsId else treeId + "_" + newsId
        }
        val cleanId = rawId.trim().replace(rawIdHost, "").replace(rawIdNoise, "")
        if (cleanId.isNotEmpty()) return cleanId
        if (url == null) return "t_" + stableHash(title)
        val host = if (webVpnHost.matches(url.host)) {
            url.host.removeSuffix("-haust-edu-cn-s.haust.edu.cn").replace('-', '.') + HAUST_SUFFIX
        } else url.host
        val query = url.rawQuery?.takeIf(String::isNotEmpty)?.let { "?$it" }.orEmpty()
        return "u_" + stableHash(host + url.rawPath + query)
    }

    private fun stableHash(value: String): String {
        var hash = 2166136261u
        for (character in value) hash = (hash xor character.code.toUInt()) * 16777619u
        return hash.toString(36)
    }

    private fun URI.queryParameter(name: String): String =
        rawQuery.orEmpty().splitToSequence('&').filter(String::isNotEmpty).firstNotNullOfOrNull { part ->
            if (decodeQuery(part.substringBefore('=')) == name) decodeQuery(part.substringAfter('=', "")) else null
        }.orEmpty()

    private fun decodeQuery(value: String): String = URLDecoder.decode(value, "UTF-8")

    private fun JsonObject.string(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun space(value: String): String = value.replace(spaces, " ").trim(' ')

    private fun compactTitle(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC)
        .lowercase().replace(titleNoise, "")

    private fun asHttpsUrl(value: String, base: URI?): URI? {
        if (value.isBlank() || value.trim().startsWith('#')) return null
        val url = parseUrl(value, base) ?: return null
        val host = url.host ?: return null
        if (!url.rawUserInfo.isNullOrEmpty()) return null
        return when {
            url.scheme == "https" -> url
            url.scheme == "http" && host.endsWith(HAUST_SUFFIX) -> withOrigin(url, "https", host)
            else -> null
        }
    }

    private fun parseUrl(value: String, base: URI? = null): URI? {
        return try {
            val input = value.trim().replace("\t", "").replace("\r", "").replace("\n", "")
                .replace(" ", "%20").replace("{", "%7B").replace("}", "%7D")
            val reference = URI(input)
            val url = when {
                reference.isAbsolute -> reference
                base == null -> return null
                input.startsWith('?') -> URI(base.toString().substringBefore('#').substringBefore('?') + input)
                else -> base.resolve(reference)
            }
            val scheme = url.scheme?.lowercase() ?: return null
            if (scheme != "https" && scheme != "http") return url
            val host = url.host?.lowercase() ?: return null
            URI(withOrigin(url.normalize(), scheme, host).toASCIIString())
        } catch (_: URISyntaxException) {
            null
        }
    }

    private fun withOrigin(url: URI, scheme: String, host: String): URI = URI(buildString {
        append(scheme).append("://")
        url.rawUserInfo?.let { append(it).append('@') }
        append(host)
        val port = url.port
        if (port >= 0 && !(scheme == "https" && port == 443) && !(scheme == "http" && port == 80)) {
            append(':').append(port)
        }
        append(url.rawPath.ifEmpty { "/" })
        url.rawQuery?.let { append('?').append(it) }
        url.rawFragment?.let { append('#').append(it) }
    })
}
