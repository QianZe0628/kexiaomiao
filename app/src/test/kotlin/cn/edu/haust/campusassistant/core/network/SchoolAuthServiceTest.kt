package cn.edu.haust.campusassistant.core.network

import java.security.KeyPairGenerator
import java.util.Base64
import javax.crypto.Cipher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SchoolAuthServiceTest {
    private val startUrl = "https://cas.haust.edu.cn/cas/login"

    @Test
    fun encryptCasPasswordRoundTripsPemAndBase64PublicKeys() {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val base64Key = Base64.getEncoder().encodeToString(keyPair.public.encoded)
        val pemKey = "-----BEGIN PUBLIC KEY-----\r\n" +
            base64Key.chunked(64).joinToString("\r\n") + "\r\n-----END PUBLIC KEY-----"
        val password = " 教务-Päss+%&🔑 "
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.DECRYPT_MODE, keyPair.private)

        for (publicKey in listOf(pemKey, base64Key)) {
            val encrypted = encryptCasPassword(publicKey, password)
            assertTrue(encrypted.startsWith("__RSA__"))
            val ciphertext = encrypted.removePrefix("__RSA__")
            assertFalse(ciphertext.any(Char::isWhitespace))
            val decrypted = cipher.doFinal(Base64.getDecoder().decode(ciphertext))
            assertEquals(password, decrypted.toString(Charsets.UTF_8))
        }
    }

    @Test
    fun distinguishesInvalidCredentialsAndAccountLock() {
        val invalid = classifyAuthError("用户名或 密码错误", startUrl, statusCode = 401)
        val locked = classifyAuthError("账号已被锁定，密码错误次数过多", startUrl)

        assertTrue(invalid is SchoolLoginOutcome.InvalidCredentials)
        assertTrue(locked is SchoolLoginOutcome.AccountLocked)
    }

    @Test
    fun sendsCaptchaSliderAndSmsChallengesToInteractiveLogin() {
        for (message in listOf("图形验证码输入错误", "请拖动滑块", "短信验证码已过期", "captcha_required")) {
            val outcome = classifyAuthError(message, startUrl, statusCode = 403)
            assertTrue(outcome is SchoolLoginOutcome.NeedsInteractiveAuth)
            assertEquals(startUrl, (outcome as SchoolLoginOutcome.NeedsInteractiveAuth).startUrl)
        }
    }

    @Test
    fun distinguishesRateLimitFromGenericNetworkFailure() {
        val rateLimited = classifyAuthError("发送验证码", startUrl, statusCode = 429)
        val network = classifyAuthError("网络连接失败", startUrl)
        val unknown = classifyAuthError("unexpected error", startUrl)

        assertEquals(SchoolLoginOutcome.NetworkError("登录请求过于频繁，请稍后再试"), rateLimited)
        assertTrue(network is SchoolLoginOutcome.NetworkError)
        assertEquals(network, unknown)
    }

    @Test
    fun unsupportedAuthResponseFallsBackButServerFailureStaysANetworkError() {
        val unsupported = classifyAuthError("{}", startUrl, 200, interactiveFallback = true)
        val unavailable = classifyAuthError("Bad Gateway", startUrl, 502, interactiveFallback = true)

        assertTrue(unsupported is SchoolLoginOutcome.NeedsInteractiveAuth)
        assertTrue(unavailable is SchoolLoginOutcome.NetworkError)
    }

    @Test
    fun eamsAccountNavMatchesExpandedMarkers() {
        for (marker in listOf("安全退出", "我的课表", "stdDetail", "homeExt", "学生主页", "选课", "评教")) {
            assertTrue("Expected marker to match: $marker", eamsAccountNav.containsMatchIn(marker))
        }
    }

    @Test
    fun casAndEamsLandingPathsHandleMatrixParams() {
        for (path in listOf(
            "/cas/login",
            "/cas/login/",
            "/cas/login;jsessionid=ABC123.node1",
            "/authserver/login",
            "/authserver/login;jsessionid=XYZ",
        )) {
            assertTrue("Expected CAS login path: $path", isCasLoginPath(path))
        }
        for (path in listOf("/cas/logout", "/eams/homeExt.action")) {
            assertFalse("Unexpected CAS login path: $path", isCasLoginPath(path))
        }

        for (path in listOf(
            "/eams/loginExt.action",
            "/eams/loginExt.action;jsessionid=14FAC537.node1",
            "/eams/login.action",
        )) {
            assertTrue("Expected EAMS landing path: $path", isEamsLandingPath(path))
        }
        for (path in listOf("/eams/sso/login.action", "/eams/homeExt.action")) {
            assertFalse("Unexpected EAMS landing path: $path", isEamsLandingPath(path))
        }
    }

    @Test
    fun isAuthRedirectHandlesJsessionIdAndWebVpnShortcut() {
        assertTrue(
            SchoolHttpClient.isAuthRedirect(
                "https://jwgl.haust.edu.cn/eams/loginExt.action;jsessionid=ABC.node1",
                "",
            ),
        )
        assertTrue(
            SchoolHttpClient.isAuthRedirect(
                "https://cas.haust.edu.cn/cas/login;jsessionid=XYZ",
                "",
            ),
        )
        assertTrue(
            SchoolHttpClient.isAuthRedirect(
                "https://vpn.haust.edu.cn/portal/shortcut.html?dest=%23%21%2Flogin",
                "",
            ),
        )
        assertFalse(
            SchoolHttpClient.isAuthRedirect(
                "https://jwgl-haust-edu-cn-s.haust.edu.cn/eams/homeExt.action",
                "<html><body>安全退出 课表查询</body></html>",
            ),
        )
    }
}
