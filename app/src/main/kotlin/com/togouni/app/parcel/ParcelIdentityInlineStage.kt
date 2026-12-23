package com.togouni.app.parcel

import android.annotation.SuppressLint
import android.net.Uri
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.togouni.connector.parcel.ParcelWebPolicy
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.ParcelPlatform

internal enum class InlineIdentityTab(val label: String, val platform: ParcelPlatform) {
  TAOBAO("淘宝校园", ParcelPlatform.TAOBAO),
  PDD("拼多多", ParcelPlatform.PINDUODUO),
  JD("京东校园", ParcelPlatform.JD),
}

/**
 * HandyCode-style native M3 Expressive card shell with an embedded live official WebView stage.
 * - Preserves all user-agreement / login / captcha modals intact (never auto-clicks or hides them).
 * - Brightness lifecycle is managed safely at the parent [ParcelHubContent] level so fast swipes never leak.
 * - Offers one-tap full-screen handoff to [ParcelWebIdentityActivity] when popups need extra space.
 */
@Composable
internal fun ParcelIdentityInlineStage(
  selectedTab: InlineIdentityTab,
  onSelectTab: (InlineIdentityTab) -> Unit,
  pddEmbedMode: Boolean,
  bottomContentPadding: Dp,
  onTogglePddEmbedMode: (Boolean) -> Unit,
  onOpenIdentityContainer: (platform: ParcelPlatform, useSecondary: Boolean) -> Unit,
  onOpenOfficialApp: (platform: ParcelPlatform) -> Unit,
  onShowBanner: (String) -> Unit,
) {
  val context = LocalContext.current
  val view = LocalView.current
  val semantic = MaterialTheme.tguSemanticColors
  val lifecycleOwner = LocalLifecycleOwner.current
  var probeNonce by remember { mutableIntStateOf(0) }

  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) probeNonce++
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  val taobaoLoggedIn = remember(probeNonce) {
    ParcelIdentityLauncher.hasSessionCookie(context, ParcelIdentitySlot.CAINIAO_PRIMARY)
  }
  val pddLoggedIn = remember(probeNonce) {
    ParcelIdentityLauncher.hasSessionCookie(context, ParcelIdentitySlot.PINDUODUO)
  }
  val jdLoggedIn = remember(probeNonce) {
    ParcelIdentityLauncher.hasSessionCookie(context, ParcelIdentitySlot.JD)
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(
      start = 16.dp,
      end = 16.dp,
      top = 12.dp,
      bottom = bottomContentPadding + 20.dp,
    ),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    // Expressive M3 segmented platform selector
    item(key = "identity_segmented_bar") {
      Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(4.dp),
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          InlineIdentityTab.entries.forEach { tab ->
            val selected = tab == selectedTab
            val bg by animateColorAsState(
              targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
              label = "id_tab_bg_${tab.name}",
            )
            val fg by animateColorAsState(
              targetValue = if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
              } else {
                MaterialTheme.colorScheme.onSurfaceVariant
              },
              label = "id_tab_fg_${tab.name}",
            )
            val loggedIn = when (tab) {
              InlineIdentityTab.TAOBAO -> taobaoLoggedIn
              InlineIdentityTab.PDD -> pddEmbedMode && pddLoggedIn
              InlineIdentityTab.JD -> jdLoggedIn
            }
            Box(
              modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(18.dp))
                .background(bg)
                .clickable {
                  if (selectedTab != tab) {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onSelectTab(tab)
                  }
                }
                .padding(vertical = 10.dp, horizontal = 6.dp),
              contentAlignment = Alignment.Center,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                if (loggedIn) {
                  Box(
                    modifier = Modifier
                      .size(7.dp)
                      .clip(CircleShape)
                      .background(semantic.success),
                  )
                }
                Text(
                  text = tab.label,
                  style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                  ),
                  color = fg,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
          }
        }
      }
    }

    // Main platform stage card
    when (selectedTab) {
      InlineIdentityTab.TAOBAO -> {
        item(key = "identity_stage_taobao") {
          InlineLiveWebCodeCard(
            slot = ParcelIdentitySlot.CAINIAO_PRIMARY,
            cardTitle = "淘宝校园身份码",
            cardSubtitle = "XN 校园活码 · 空白自动触发官方刷新",
            loggedIn = taobaoLoggedIn,
            secondaryActionLabel = "",
            onSecondaryAction = {},
            onOpenFullscreen = { onOpenIdentityContainer(ParcelPlatform.TAOBAO, false) },
            onOpenOfficialApp = { onOpenOfficialApp(ParcelPlatform.TAOBAO) },
            onCookiesChanged = { probeNonce++ },
            onShowBanner = onShowBanner,
          )
        }
      }

      InlineIdentityTab.PDD -> {
        item(key = "identity_stage_pdd") {
          if (pddEmbedMode) {
            InlineLiveWebCodeCard(
              slot = ParcelIdentitySlot.PINDUODUO,
              cardTitle = "拼多多官方身份码",
              cardSubtitle = "支持一键扫码登录（与主号 App 同时在线不互挤）",
              loggedIn = pddLoggedIn,
              secondaryActionLabel = "切回 App 模式",
              onSecondaryAction = { onTogglePddEmbedMode(false) },
              onOpenFullscreen = { onOpenIdentityContainer(ParcelPlatform.PINDUODUO, false) },
              onOpenOfficialApp = { onOpenOfficialApp(ParcelPlatform.PINDUODUO) },
              onCookiesChanged = { probeNonce++ },
              onShowBanner = onShowBanner,
            )
          } else {
            PddAppDirectCard(
              onLaunchApp = { onOpenOfficialApp(ParcelPlatform.PINDUODUO) },
              onEnableEmbed = { onTogglePddEmbedMode(true) },
            )
          }
        }
      }

      InlineIdentityTab.JD -> {
        item(key = "identity_stage_jd") {
          InlineLiveWebCodeCard(
            slot = ParcelIdentitySlot.JD,
            cardTitle = "京东校园身份码",
            cardSubtitle = "官方 SVG 活码 · 点击条码可横屏放大",
            loggedIn = jdLoggedIn,
            secondaryActionLabel = "",
            onSecondaryAction = {},
            onOpenFullscreen = { onOpenIdentityContainer(ParcelPlatform.JD, false) },
            onOpenOfficialApp = { onOpenOfficialApp(ParcelPlatform.JD) },
            onCookiesChanged = { probeNonce++ },
            onShowBanner = onShowBanner,
          )
        }
      }
    }

    // Subtle security & privacy footer strip
    item(key = "identity_privacy_footer") {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.Shield,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
          modifier = Modifier.size(16.dp),
        )
        Text(
          text = "安全提示：身份码直接从官方页面加载，本应用不会保存或截取您的账号与二维码；如遇验证弹窗可直接点击操作或切换全屏。",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun InlineLiveWebCodeCard(
  slot: ParcelIdentitySlot,
  cardTitle: String,
  cardSubtitle: String,
  loggedIn: Boolean,
  secondaryActionLabel: String,
  onSecondaryAction: () -> Unit,
  onOpenFullscreen: () -> Unit,
  onOpenOfficialApp: () -> Unit,
  onCookiesChanged: () -> Unit,
  onShowBanner: (String) -> Unit,
) {
  val context = LocalContext.current
  val semantic = MaterialTheme.tguSemanticColors
  val targetUrl = remember(slot) { ParcelIdentityLauncher.getSavedUrl(context, slot) }
  val loginUrl = remember(slot) { ParcelIdentityLauncher.getLoginUrl(context, slot) }
  val cookieDomains = remember(slot) { ParcelIdentityLauncher.getCookieDomains(context, slot) }
  val (sameOriginFrom, sameOriginTo) = remember(slot) { ParcelIdentityLauncher.getSameOriginRule(context, slot) }
  val shimJs = remember(sameOriginFrom, sameOriginTo) {
    if (sameOriginFrom.isNotBlank() && sameOriginTo.isNotBlank()) {
      ParcelWebPolicy.buildSameOriginShimJs(sameOriginFrom, sameOriginTo)
    } else {
      ""
    }
  }
  val resolvedLoginUrl = remember(loginUrl, targetUrl) {
    when {
      loginUrl.isBlank() -> ""
      loginUrl.contains("?") -> loginUrl
      else -> "$loginUrl?redirectURL=${Uri.encode(targetUrl)}"
    }
  }

  var webViewRef by remember(slot) { mutableStateOf<WebView?>(null) }
  var progress by remember(slot) { mutableIntStateOf(0) }

  DisposableEffect(slot) {
    onDispose {
      webViewRef?.apply {
        stopLoading()
        destroy()
      }
      webViewRef = null
    }
  }

  val viewportHeight = when (slot) {
    ParcelIdentitySlot.PINDUODUO -> 520.dp
    ParcelIdentitySlot.JD -> 360.dp
    else -> 460.dp
  }
  TguBentoCard(contentPadding = 12.dp) {
    // Card Header
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MaterialTheme.colorScheme.primaryContainer,
          contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
          modifier = Modifier.size(40.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Rounded.QrCode2,
              contentDescription = null,
              modifier = Modifier.size(22.dp),
            )
          }
        }
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = cardTitle,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = cardSubtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
      Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(
          onClick = {
            val wv = webViewRef
            if (slot == ParcelIdentitySlot.JD && wv != null) {
              wv.evaluateJavascript("window.__tguJdRefresh ? window.__tguJdRefresh() : false") { res ->
                if (res != "true") wv.reload()
              }
            } else {
              wv?.reload()
            }
          },
          modifier = Modifier.size(36.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.Refresh,
            contentDescription = "刷新活码",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
          )
        }
        IconButton(
          onClick = onOpenFullscreen,
          modifier = Modifier.size(36.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.Fullscreen,
            contentDescription = "全屏模式",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
          )
        }
      }
    }

    Spacer(modifier = Modifier.height(12.dp))

    // Embedded Live Official WebView Viewport (pure white backdrop for barcode scanner contrast)
    if (ParcelIdentityLauncher.isValidHttpsUrl(targetUrl)) {
      Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color.White,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier
          .fillMaxWidth()
          .height(viewportHeight),
      ) {
        Box(modifier = Modifier.fillMaxSize()) {
          key(slot, targetUrl) {
            AndroidView(
              modifier = Modifier.fillMaxSize(),
              factory = { ctx ->
                WebView(ctx).apply {
                  layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                  )
                  setLayerType(View.LAYER_TYPE_HARDWARE, null)
                  settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    loadsImagesAutomatically = true
                    blockNetworkImage = false
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    textZoom = 100
                    builtInZoomControls = false
                    displayZoomControls = false
                    mediaPlaybackRequiresUserGesture = false
                    setSupportMultipleWindows(false)
                    javaScriptCanOpenWindowsAutomatically = true
                    allowContentAccess = slot != ParcelIdentitySlot.JD
                    allowFileAccess = false
                    mixedContentMode = if (slot == ParcelIdentitySlot.PINDUODUO) {
                      WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    } else {
                      WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    }
                    cacheMode = WebSettings.LOAD_DEFAULT
                    // Keep default Android WebView UA for Taobao & JD (matching HandyCode); only clean UA for PDD
                    if (slot == ParcelIdentitySlot.PINDUODUO) {
                      userAgentString = userAgentString
                        .replace("; wv)", ")")
                        .replace("Version/4.0 ", "")
                    }
                  }
                  val webView = this
                  CookieManager.getInstance().apply {
                    setAcceptCookie(true)
                    setAcceptThirdPartyCookies(webView, slot != ParcelIdentitySlot.JD)
                  }
                  var docStartOk = false
                  if (shimJs.isNotEmpty() && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                    runCatching {
                      WebViewCompat.addDocumentStartJavaScript(webView, shimJs, setOf("*"))
                      docStartOk = true
                    }
                  }
                  webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                      view: WebView?,
                      request: WebResourceRequest?,
                    ): Boolean = ParcelWebPolicy.shouldBlockExternalScheme(request?.url?.toString().orEmpty())

                    override fun onPageFinished(view: WebView?, url: String?) {
                      if (shimJs.isNotEmpty() && !docStartOk) {
                        view?.evaluateJavascript(shimJs, null)
                      }
                      when (slot) {
                        ParcelIdentitySlot.CAINIAO_PRIMARY -> {
                          view?.evaluateJavascript(ParcelWebPolicy.buildTaobaoIdentityHelperJs(), null)
                        }
                        ParcelIdentitySlot.JD -> {
                          view?.evaluateJavascript(ParcelWebPolicy.buildJdIdentityProjectionJs(), null)
                        }
                        ParcelIdentitySlot.PINDUODUO -> {
                          view?.evaluateJavascript(ParcelWebPolicy.buildPddQrLoginJs(), null)
                        }
                        else -> Unit
                      }
                      if (slot == ParcelIdentitySlot.PINDUODUO) {
                        // Auto-fit horizontal overflow (e.g. PDD 375px layout inside a 320dp Bento card)
                        val fitWidthJs = """
                          (function(){
                            function fit(){
                              var el=document.documentElement;
                              if(!el)return;
                              el.style.zoom='1';
                              var w=window.innerWidth||0, sw=el.scrollWidth||0;
                              if(w>0 && sw>w+2){
                                var z=Math.max(0.76, Math.min(1, (w-2)/sw));
                                el.style.zoom=z.toFixed(3);
                              }
                            }
                            fit();
                            setTimeout(fit, 500);
                            setTimeout(fit, 1200);
                          })();
                        """.trimIndent()
                        view?.evaluateJavascript(fitWidthJs, null)
                      }
                      CookieManager.getInstance().flush()
                      onCookiesChanged()
                    }
                  }
                  webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                      progress = newProgress
                    }

                    override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                      val msg = consoleMessage?.message().orEmpty()
                      if (slot == ParcelIdentitySlot.PINDUODUO && msg.startsWith("__TGU_PDD_QR_SAVE__:")) {
                        val b64 = msg.removePrefix("__TGU_PDD_QR_SAVE__:")
                        ParcelIdentityLauncher.savePddQrAndOpenScanner(ctx, b64) { toast ->
                          onShowBanner(toast)
                        }
                        return true
                      }
                      return false
                    }
                  }
                  loadUrl(targetUrl)
                  webViewRef = this
                }
              },
            )
          }
          if (progress in 1..99) {
            LinearProgressIndicator(
              progress = { progress / 100f },
              modifier = Modifier
                .fillMaxWidth()
                .height(2.5.dp)
                .align(Alignment.TopCenter),
            )
          }
        }
      }
    } else {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(160.dp)
          .clip(RoundedCornerShape(20.dp))
          .background(MaterialTheme.colorScheme.surfaceContainerLow),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = "尚未配置官方 H5 入口",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    Spacer(modifier = Modifier.height(12.dp))

    // Native Bottom Action Strip
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      if (!loggedIn && resolvedLoginUrl.isNotBlank()) {
        Button(
          onClick = { webViewRef?.loadUrl(resolvedLoginUrl) },
          contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        ) {
          Icon(Icons.AutoMirrored.Rounded.Login, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("立即登录")
        }
      } else {
        TguStatusPill(
          label = if (loggedIn) "已登录" else "待登录",
          dotColor = if (loggedIn) semantic.success else MaterialTheme.colorScheme.outline,
        )
      }

      if (secondaryActionLabel.isNotBlank()) {
        FilledTonalButton(
          onClick = onSecondaryAction,
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        ) {
          Text(secondaryActionLabel, maxLines = 1)
        }
      }

      Spacer(modifier = Modifier.weight(1f))

      IconButton(
        onClick = onOpenOfficialApp,
        modifier = Modifier.size(36.dp),
      ) {
        Icon(
          imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
          contentDescription = "打开官方 App",
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(18.dp),
        )
      }
      if (cookieDomains.isNotEmpty()) {
        IconButton(
          onClick = {
            ParcelWebIdentityActivity.clearPlatformCookies(cookieDomains)
            onCookiesChanged()
            webViewRef?.loadUrl(targetUrl)
            onShowBanner("已清除当前平台登录态")
          },
          modifier = Modifier.size(36.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.DeleteSweep,
            contentDescription = "清除登录态",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun PddAppDirectCard(
  onLaunchApp: () -> Unit,
  onEnableEmbed: () -> Unit,
) {
  TguBentoCard(contentPadding = 20.dp) {
    Column(
      modifier = Modifier.fillMaxWidth(),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.size(56.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = Icons.Rounded.QrCode2,
            contentDescription = null,
            modifier = Modifier.size(28.dp),
          )
        }
      }
      Spacer(modifier = Modifier.height(14.dp))
      Text(
        text = "拼多多直达身份码",
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onSurface,
      )
      Spacer(modifier = Modifier.height(6.dp))
      Text(
        text = "跳过首页广告直达拼多多 App 身份码页，不顶掉主号登录态",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
      )
      Spacer(modifier = Modifier.height(18.dp))
      Button(
        onClick = onLaunchApp,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(vertical = 13.dp),
      ) {
        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text("直达拼多多身份码", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
      }
      Spacer(modifier = Modifier.height(16.dp))
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "启用内嵌活码卡片",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = "适合小号关联大号手机号使用，网页登录可能与 App 互踢",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Spacer(modifier = Modifier.width(10.dp))
          Switch(checked = false, onCheckedChange = { if (it) onEnableEmbed() })
        }
      }
    }
  }
}


