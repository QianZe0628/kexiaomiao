package cn.edu.haust.scraper.notices

import java.time.Year
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticeParserTest {
    @Test
    fun collegeCatalogContainsAllLegacySourcesInOrder() {
        val ids = listOf(
            "jd", "cl", "cd", "ng", "dx", "rj", "tmgc", "hgzy", "spsw", "nx", "dk", "lx", "math", "wl",
            "yxb", "yx", "yg", "hl", "sxy", "zs", "rw", "fx", "wy", "yssj", "ty", "yy", "mdlgxy", "gjxy", "lzsy", "hlsy",
        )
        assertEquals(30, CollegeCatalog.all.size)
        assertEquals(ids, CollegeCatalog.all.map(CollegeSource::id))
        assertEquals(
            CollegeSource("ng", "农业装备工程学院", "农装学院", "ng.haust.edu.cn",
                "https://ng.haust.edu.cn/xin_list.jsp?urltype=tree.TreeTempUrl&wbtreeid=1037"),
            CollegeCatalog.findById("ng"),
        )
        assertNull(CollegeCatalog.findById("NG"))
    }

    @Test
    fun portalColumnUrlUsesLegacyPathAndQuery() {
        val prefix = "https://i-haust-edu-cn-s.haust.edu.cn/portal-api/v3/cms/content/getColumncontents?kw="
        val suffix = "&loadContent=false&loadPicContents=true&sf_request_type=ajax"
        assertEquals(
            prefix + "&columnId=remote-1120073&pageNo=1&pageSize=20" + suffix,
            NoticeParser.portalColumnUrl(NoticeParser.COLUMN_SCHOOL),
        )
        assertEquals(
            prefix + "&columnId=remote-1120074&pageNo=2&pageSize=10" + suffix,
            NoticeParser.portalColumnUrl(NoticeParser.COLUMN_NEWS, pageNo = 2, pageSize = 10),
        )
    }

    @Test
    fun portalParsesListAndResolvesUrls() {
        val json = """
            {"data":{"allContents":[
              {"id":101,"title":" 全校　大会\n通知 ","releaseStartTime":"2026-1-2T14:00:00",
               "createTime":"2025-12-31","url":"http://www.haust.edu.cn/info/1/101.htm"},
              {"id":"n-2","title":"学术讲座通知","createTime":"发布于2026年2月3日","url":"/content/view?id=2"},
              {"id":"n-3","title":"链接暂缺的通知","url":"javascript:void(0)"},
              {"id":"empty","title":"  "}
            ]}}
        """.trimIndent()
        val items = NoticeParser.parsePortalColumnJson(json, NoticeSourceKind.SCHOOL, "全校通知")
        assertEquals(
            NoticeListItem("school:1_101", "1_101", NoticeSourceKind.SCHOOL, "school", "全校通知",
                "全校 大会 通知", "2026-01-02", "https://www.haust.edu.cn/info/1/101.htm"),
            items[0],
        )
        assertEquals("school:n-2", items[1].key)
        assertEquals("2026-02-03", items[1].date)
        assertEquals(NoticeParser.PORTAL_ORIGIN + "/content/view?id=2", items[1].url)
        assertEquals("", items[2].url)
        assertEquals(3, items.size)
    }

    @Test
    fun portalDistinguishesEmptyListFromMalformedOrExpiredResponse() {
        fun parse(json: String) = NoticeParser.parsePortalColumnJson(json, NoticeSourceKind.NEWS, "校园新闻")
        assertEquals(emptyList<NoticeListItem>(), parse("""{"data":{"allContents":[]}}"""))
        assertThrows(IllegalArgumentException::class.java) { parse("<html>无法读取</html>") }
        assertThrows(IllegalArgumentException::class.java) { parse("""{"data":{"allContents":[{"title":""}]}}""") }
        assertThrows(IllegalArgumentException::class.java) { parse("""{"code":"401","data":{"allContents":[]}}""") }
    }

    @Test
    fun jwcListParsesDynamicLinksAndNormalizesDirectAndVpnKeys() {
        val html = """
            <nav><a href="?wbnewsid=900">导航中的测试公告</a></nav>
            <ul>
              <li><a href="?wbtreeid=1001&amp;wbnewsid=901" title=" 关于期末考试安排 ">截断...</a><span>2026年1月2日</span></li>
              <li><a href="info/1001/901.htm?wbnewsid=901">重复的考试安排</a></li>
              <li><a href="info/1001/902.htm">没有教务参数的链接</a></li>
              <li><a href="?wbnewsid=903">另一条教务通知</a><span>1-04</span></li>
            </ul>
        """.trimIndent()
        val items = NoticeParser.parseJwcListHtml(html, NoticeParser.JWC_LIST_DIRECT)
        assertEquals(
            NoticeListItem("jwc:1001_901", "1001_901", NoticeSourceKind.JWC, "jwc", "教务处",
                "关于期末考试安排", "2026-01-02", NoticeParser.JWC_LIST_DIRECT + "?wbtreeid=1001&wbnewsid=901"),
            items[0],
        )
        assertEquals(listOf("jwc:1001_901", "jwc:903"), items.map(NoticeListItem::key))
        assertEquals("", items[1].date)
        val viaVpn = NoticeParser.parseJwcListHtml(html, NoticeParser.JWC_LIST_WEBVPN)
        assertEquals(items.map(NoticeListItem::key), viaVpn.map(NoticeListItem::key))
        assertTrue(viaVpn[0].url.startsWith(NoticeParser.JWC_LIST_WEBVPN))
    }

    @Test
    fun collegeListParsesStaticAndDynamicLinksWithLocalDates() {
        val college = requireNotNull(CollegeCatalog.findById("jd"))
        val html = """
            <div class="site_subnav"><a href="/info/1045/99.htm">导航栏目公告</a></div>
            <ul>
              <li><div><a href="http://jd.haust.edu.cn/info/1045/7777.htm">学院&nbsp;学术报告通知</a><span>11-23</span></div><time>2026/11/25</time></li>
              <li><a href="https://jd.haust.edu.cn/info/1045/7777.htm">重复的学术报告</a></li>
              <li><a href="../content.jsp?wbtreeid=1045&amp;wbnewsid=7778">学院教学活动通知</a><span>11-24</span></li>
              <li><a href="http://public.example/info/1045/7779.htm">外部明文站点公告</a></li>
              <li><a href="/info/1045/7780.htm">首页</a></li>
            </ul>
        """.trimIndent()
        val items = NoticeParser.parseCollegeListHtml(html, college.listUrl, college)
        assertEquals(
            NoticeListItem("jd:1045_7777", "1045_7777", NoticeSourceKind.COLLEGE, "jd", "机电学院",
                "学院 学术报告通知", "2026-11-25", "https://jd.haust.edu.cn/info/1045/7777.htm"),
            items[0],
        )
        assertEquals(listOf("jd:1045_7777", "jd:1045_7778"), items.map(NoticeListItem::key))
        assertEquals(Year.now().toString() + "-11-24", items[1].date)
        assertEquals("https://jd.haust.edu.cn/content.jsp?wbtreeid=1045&wbnewsid=7778", items[1].url)
    }

    @Test
    fun bodyParsesRelatedTitleParagraphsRealImagesAndFormAttachments() {
        val html = """
            <html><head><title>关于体测补考的通知-河南科技大学</title></head><body>
              <header><img src="/images/logo.png"></header>
              <form name="_newscontent_fromname">
                <h1>关于体测补考的通知</h1><h2>发布时间：2026年2月3日</h2>
                <div id="vsb_content_1">
                  <p>请同学们&nbsp;按时参加补考。<br>请带学生证。</p>
                  <p>第二段&nbsp;<strong>安排</strong>。</p>
                  <div hidden>隐藏内容</div><script>irrelevant()</script>
                  <img src="/images/logo.png">
                  <img src="/_upload/qrcode.jpg" alt="二维码">
                  <img src="/_upload/tiny.jpg" style="width: 24px; height: 24px">
                  <img data-src="/images/blank.gif" data-original="/__local/1/2/notice-table.jpg" src="/images/spacer.gif">
                  <img src="/__local/1/2/notice-table.jpg">
                  <a href="/_upload/photo.jpg"><img data-lazy-src="/_upload/photo.jpg"></a>
                </div>
                <div><a href="/_upload/plan.pdf">补考安排&nbsp;PDF</a></div>
                <div><a href="/system/download.jsp?file=1" title="报名表"></a></div>
              </form>
              <a href="/_upload/unrelated.pdf">其他附件</a>
            </body></html>
        """.trimIndent()
        val host = "https://cl.haust.edu.cn"
        val url = "$host/info/1045/888.htm"
        val body = NoticeParser.parseNoticeBodyHtml(html, url, "《关于体测补考的通知》", "2026-02-01", "材料学院")
        assertEquals(
            NoticeBody(
                title = "关于体测补考的通知",
                date = "2026-02-03",
                sourceName = "材料学院",
                paragraphs = listOf("请同学们 按时参加补考。", "请带学生证。", "第二段 安排。"),
                imageUrls = listOf("$host/__local/1/2/notice-table.jpg", "$host/_upload/photo.jpg"),
                attachments = listOf(
                    NoticeAttachment("补考安排 PDF", "$host/_upload/plan.pdf"),
                    NoticeAttachment("报名表", "$host/system/download.jsp?file=1"),
                ),
                originalUrl = url,
            ),
            body,
        )
    }

    @Test
    fun bodyRejectsUnrelatedAndLoginPagesAndUsesMissingMetadataFallbacks() {
        val url = "https://cl.haust.edu.cn/info/1045/888.htm"
        val expected = "关于体测补考的通知"
        fun parse(html: String) = NoticeParser.parseNoticeBodyHtml(html, url, expected, "2026-02-01")
        assertTrue(parse("<article><h1>无关的通知标题</h1><p>其他内容</p></article>").paragraphs.isEmpty())
        assertTrue(parse("<article><h1>$expected</h1><p>请先登录</p></article>").paragraphs.isEmpty())
        assertTrue(parse("<form><input type=password></form><article><h1>$expected</h1><p>其他内容</p></article>")
            .paragraphs.isEmpty())
        val fallback = parse("""<div class="v_news_content"><p>正文段落</p></div>""")
        assertEquals(expected, fallback.title)
        assertEquals("2026-02-01", fallback.date)
        assertEquals(listOf("正文段落"), fallback.paragraphs)
        val withoutExpected = NoticeParser.parseNoticeBodyHtml(
            "<article><header><h1>$expected</h1></header><p>正文段落</p></article>", url,
        )
        assertEquals(expected, withoutExpected.title)
        assertEquals(listOf("正文段落"), withoutExpected.paragraphs)
    }

    @Test
    fun webVpnAliasPreservesPathQueryAndFragmentAndExcludesLoginHosts() {
        assertEquals(NoticeParser.JWC_LIST_WEBVPN, NoticeParser.toWebVpnUrl(NoticeParser.JWC_LIST_DIRECT))
        assertEquals(
            "https://foo-bar-haust-edu-cn-s.haust.edu.cn/info/x%20y.htm?a=1#detail",
            NoticeParser.toWebVpnUrl(" http://foo.bar.HAUST.edu.cn:80/info/x%20y.htm?a=1#detail "),
        )
        assertEquals(NoticeParser.JWC_LIST_WEBVPN, NoticeParser.toWebVpnUrl(NoticeParser.JWC_LIST_WEBVPN))
        assertEquals(NoticeParser.JWC_LIST_WEBVPN, NoticeParser.toWebVpnUrl(NoticeParser.JWC_LIST_WEBVPN.replace("https:", "http:")))
        assertEquals("http://cas.haust.edu.cn/cas/login", NoticeParser.toWebVpnUrl("http://cas.haust.edu.cn/cas/login"))
        assertEquals("https://vpn.haust.edu.cn/", NoticeParser.toWebVpnUrl("https://vpn.haust.edu.cn"))
        assertEquals("https://example.org/path", NoticeParser.toWebVpnUrl("https://example.org/path"))
        assertEquals("/relative", NoticeParser.toWebVpnUrl(" /relative "))
    }

    @Test
    fun sortAndDedupeKeepsNewestKeysAndMergesNormalizedSameDayTitles() {
        val jwc = NoticeListItem("jwc:1", "1", NoticeSourceKind.JWC, "jwc", "教务处",
            "ＡＢＣ报名通知！", "2026-02-03", "https://jwc.haust.edu.cn/info/1/1.htm")
        val mirror = jwc.copy(key = "school:2", id = "2", sourceKind = NoticeSourceKind.SCHOOL,
            sourceId = "school", sourceName = "全校通知", url = "https://www.haust.edu.cn/info/1/2.htm")
        val sameTitle = mirror.copy(key = "news:3", id = "3", sourceKind = NoticeSourceKind.NEWS,
            sourceId = "news", title = " abc 报名通知")
        val oldKey = jwc.copy(date = "2026-01-01", title = "较早版本的通知")
        val otherDay = mirror.copy(key = "school:4", id = "4", date = "2026-02-04", title = "ABC报名通知")
        val result = NoticeParser.sortAndDedupe(listOf(oldKey, jwc, mirror, sameTitle, otherDay))
        assertEquals(listOf(otherDay, jwc.copy(fallbackUrl = mirror.url)), result)
    }
}
