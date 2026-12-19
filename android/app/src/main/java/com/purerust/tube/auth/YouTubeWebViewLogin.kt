package com.purerust.tube.auth

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.purerust.tube.ui.components.OneUiLoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.util.concurrent.atomic.AtomicBoolean

private const val GOOGLE_YOUTUBE_LOGIN_URL =
    "https://accounts.google.com/ServiceLogin?service=youtube&uilel=3&passive=true" +
        "&continue=https%3A%2F%2Fm.youtube.com%2Fsignin%3Faction_handle_signin%3Dtrue" +
        "%26app%3Dm%26next%3Dhttps%253A%252F%252Fm.youtube.com%252F"

// Clean Chrome Android UA (no "; wv") so Google OAuth never rejects WebView with disallowed_useragent
private const val CHROME_ANDROID_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; SM-S928B) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.6778.135 Mobile Safari/537.36"

/**
 * Jetpack Compose WebView login flow for Google / YouTube Sign-In.
 *
 * Overrides User-Agent to standard Chrome Android to bypass WebView OAuth restrictions,
 * intercepts page transitions to poll [CookieManager] for `SAPISID` / `__Secure-3PAPISID`,
 * and automatically stores the extracted session via [AccountSessionManager].
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeWebViewLogin(
    onCookiesExtracted: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    accountSessionManager: AccountSessionManager? = null,
) {
    var loadProgress by remember { mutableFloatStateOf(0.1f) }
    var statusText by remember { mutableStateOf("Đăng nhập tài khoản Google để đồng bộ YouTube") }
    val extractedOnce = remember { AtomicBoolean(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun pollAndDeliverCookies(forceCheck: Boolean = false): Boolean {
        val cm = CookieManager.getInstance()
        val wwwCookies = cm.getCookie("https://www.youtube.com").orEmpty()
        val mobileCookies = cm.getCookie("https://m.youtube.com").orEmpty()
        val merged = mergeCookieStrings(wwwCookies, mobileCookies)

        val hasSapisid = merged.contains("SAPISID=") || merged.contains("__Secure-3PAPISID=")
        val hasSid = merged.contains("SID=") || merged.contains("HSID=") || merged.contains("__Secure-3PSID=")

        if (hasSapisid && (hasSid || forceCheck)) {
            if (extractedOnce.compareAndSet(false, true)) {
                statusText = "Đang hoàn tất đăng nhập..."
                accountSessionManager?.saveCookies(merged, accountLabel = "Tài khoản YouTube")
                onCookiesExtracted(merged)
            }
            return true
        }
        return false
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                destroy()
            }
            webViewRef = null
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar with status & dismiss
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Liên kết tài khoản YouTube",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (loadProgress < 1f) {
                    OneUiLoadingIndicator(size = 24.dp)
                }
                TextButton(onClick = onDismiss) {
                    Text("Đóng")
                }
            }

            AndroidView(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                factory = { context ->
                    WebView(context).apply {
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)

                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.userAgentString = CHROME_ANDROID_USER_AGENT

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                loadProgress = newProgress / 100f
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                val currentUrl = url.orEmpty()
                                if (currentUrl.contains("youtube.com")) {
                                    statusText = "Đang kiểm tra phiên YouTube..."
                                    pollAndDeliverCookies(forceCheck = false)
                                }
                            }

                            override fun doUpdateVisitedHistory(
                                view: WebView?,
                                url: String?,
                                isReload: Boolean,
                            ) {
                                super.doUpdateVisitedHistory(view, url, isReload)
                                if (url.orEmpty().contains("youtube.com")) {
                                    pollAndDeliverCookies(forceCheck = false)
                                }
                            }
                        }

                        loadUrl(GOOGLE_YOUTUBE_LOGIN_URL)
                        webViewRef = this
                    }
                },
            )

            // Bottom action bar for manual completion check
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(modifier = Modifier.weight(1f))
                Button(
                    onClick = {
                        if (!pollAndDeliverCookies(forceCheck = true)) {
                            statusText = "Vui lòng hoàn tất đăng nhập tài khoản Google trước"
                        }
                    },
                    shape = RoundedCornerShape(50),
                ) {
                    Text("Hoàn tất đăng nhập")
                }
            }
        }
    }
}

private fun mergeCookieStrings(first: String, second: String): String {
    val map = linkedMapOf<String, String>()
    fun ingest(raw: String) {
        raw.split(";").forEach { entry ->
            val idx = entry.indexOf('=')
            if (idx > 0) {
                val k = entry.substring(0, idx).trim()
                val v = entry.substring(idx + 1).trim()
                if (k.isNotEmpty() && v.isNotEmpty()) {
                    map[k] = v
                }
            }
        }
    }
    ingest(first)
    ingest(second)
    return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
}
