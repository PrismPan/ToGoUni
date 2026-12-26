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
import androidx.compose.foundation.background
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
import com.togouni.core.designsystem.components.TguMochiHeroStage
import com.togouni.core.designsystem.components.TguMochiListCard
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiSegmentContent
import com.togouni.core.model.ParcelPlatform
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.MochiWavyProgressBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiMaterialsScope
import ui.feice.mochi.theme.MochiTheme

internal enum class InlineIdentityTab(val label: String, val platform: ParcelPlatform) {
  TAOBAO("淘宝校园", ParcelPlatform.TAOBAO),
  PDD("拼多多", ParcelPlatform.PINDUODUO),
  JD("京东校园", ParcelPlatform.JD),
}

/**
 * Pure Mochi card shell with an embedded live official WebView stage isolated in MochiMaterialsScope.
 * - Preserves all user-agreement / login / captcha modals intact (never auto-clicks or hides them).
 * - Brightness lifecycle is managed safely at the parent [ParcelHubContent] level.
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
  val tabLabels = remember { InlineIdentityTab.entries.map { it.label }.toImmutableList() }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(
      start = 16.dp,
      end = 16.dp,
      top = 12.dp,
      bottom = bottomContentPadding + 20.dp,
    ),
    verticalArrangement = Arrangement.spacedBy(14.dp),
    flingBehavior = MochiScrollDefaults.flingBehavior(),
  ) {
    item(key = "identity_segmented_bar") {
      MochiSegmentedControl(
        selectedIndex = selectedTab.ordinal,
        onSelect = { idx ->
          val next = InlineIdentityTab.entries.getOrNull(idx) ?: return@MochiSegmentedControl
          if (selectedTab != next) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onSelectTab(next)
          }
        },
        items = tabLabels,
        modifier = Modifier.fillMaxWidth(),
      )
    }

    item(key = "identity_stage_body") {
      TguMochiSegmentContent(
        targetState = selectedTab,
        directionProvider = { from, to -> to.ordinal.compareTo(from.ordinal) },
        allowScale = false,
        label = "parcel_identity_platform_switch",
      ) { activePlatformTab ->
        when (activePlatformTab) {
          InlineIdentityTab.TAOBAO -> {
            InlineLiveWebCodeCard(
              slot = ParcelIdentitySlot.CAINIAO_PRIMARY,
              cardTitle = "淘宝校园身份码",
              cardSubtitle = "XN 校园活码，空白自动触发官方刷新",
              loggedIn = taobaoLoggedIn,
              secondaryActionLabel = "",
              onSecondaryAction = {},
              onOpenFullscreen = { onOpenIdentityContainer(ParcelPlatform.TAOBAO, false) },
              onOpenOfficialApp = { onOpenOfficialApp(ParcelPlatform.TAOBAO) },
              onCookiesChanged = { probeNonce++ },
              onShowBanner = onShowBanner,
            )
          }

          InlineIdentityTab.PDD -> {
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

          InlineIdentityTab.JD -> {
            InlineLiveWebCodeCard(
              slot = ParcelIdentitySlot.JD,
              cardTitle = "京东校园身份码",
              cardSubtitle = "官方 SVG 活码，点击条码可横屏放大",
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
    }

    item(key = "identity_privacy_footer") {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        TguIcon(
          name = TguIconNames.SHIELD,
          contentDescription = null,
          tint = MochiTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
          size = 16.dp,
        )
        Text(
          text = "安全提示：身份码直接从官方页面加载，本应用不会保存或截取您的账号与二维码；如遇验证弹窗可直接点击操作或切换全屏。",
          style = MochiTheme.textStyles.bodySmall,
          color = MochiTheme.colorScheme.onSurfaceVariant,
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
  TguMochiListCard(showDividers = false) {
    Column(modifier = Modifier.padding(14.dp)) {
      TguMochiListRow(
        title = cardTitle,
        subtitle = cardSubtitle,
        leading = {
          TguIcon(
            name = TguIconNames.PAY_CODE,
            contentDescription = null,
            tint = MochiTheme.colorScheme.onSurfaceVariant,
            size = 20.dp,
          )
        },
        leadingStyle = MochiListLeadingStyle.Symbol,
        trailing = {
          Row(verticalAlignment = Alignment.CenterVertically) {
            MochiIconButton(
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
              size = MochiButtonDefaults.IconSizeSmall,
              style = MochiButtonStyle.Text,
            ) {
              TguIcon(
                name = TguIconNames.REFRESH,
                contentDescription = "刷新活码",
                tint = MochiTheme.colorScheme.onSurfaceVariant,
                size = 18.dp,
              )
            }
            MochiIconButton(
              onClick = onOpenFullscreen,
              size = MochiButtonDefaults.IconSizeSmall,
              style = MochiButtonStyle.Text,
            ) {
              TguIcon(
                name = TguIconNames.MAXIMIZE,
                contentDescription = "全屏模式",
                tint = MochiTheme.colorScheme.primary,
                size = 18.dp,
              )
            }
          }
        },
      )

      Spacer(modifier = Modifier.height(8.dp))

      // Embedded Live Official WebView Viewport (pure white backdrop + MochiMaterialsScope isolation)
      if (ParcelIdentityLauncher.isValidHttpsUrl(targetUrl)) {
        MochiMaterialsScope(MochiMaterials()) {
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .height(viewportHeight)
              .clip(MochiRoundedRectangle(20.dp))
              .background(Color.White),
          ) {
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
              MochiWavyProgressBar(
                progress = progress / 100f,
                active = false,
                amplitude = 0.dp,
                modifier = Modifier
                  .fillMaxWidth()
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
            .clip(MochiRoundedRectangle(20.dp))
            .background(MochiTheme.colorScheme.surfaceContainerLow),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            text = "尚未配置官方 H5 入口",
            style = MochiTheme.textStyles.bodyMedium,
            color = MochiTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      Spacer(modifier = Modifier.height(12.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        if (!loggedIn && resolvedLoginUrl.isNotBlank()) {
          MochiButton(
            onClick = { webViewRef?.loadUrl(resolvedLoginUrl) },
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
          ) {
            Text("立即登录", maxLines = 1, softWrap = false)
          }
        } else {
          TguMochiStatusChip(
            text = if (loggedIn) "已登录" else "待登录",
            tone = if (loggedIn) TguMochiTone.SUCCESS else TguMochiTone.NEUTRAL,
          )
        }

        if (secondaryActionLabel.isNotBlank()) {
          MochiButton(
            onClick = onSecondaryAction,
            style = MochiButtonStyle.Tonal,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
          ) {
            Text(secondaryActionLabel, maxLines = 1)
          }
        }

        Spacer(modifier = Modifier.weight(1f))

        MochiIconButton(
          onClick = onOpenOfficialApp,
          size = MochiButtonDefaults.IconSizeSmall,
          style = MochiButtonStyle.Text,
        ) {
          TguIcon(
            name = TguIconNames.EXTERNAL_LINK,
            contentDescription = "打开官方 App",
            tint = MochiTheme.colorScheme.onSurfaceVariant,
            size = 18.dp,
          )
        }
        if (cookieDomains.isNotEmpty()) {
          MochiIconButton(
            onClick = {
              ParcelWebIdentityActivity.clearPlatformCookies(cookieDomains)
              onCookiesChanged()
              webViewRef?.loadUrl(targetUrl)
              onShowBanner("已清除当前平台登录态")
            },
            size = MochiButtonDefaults.IconSizeSmall,
            style = MochiButtonStyle.Text,
          ) {
            TguIcon(
              name = TguIconNames.ERASER,
              contentDescription = "清除登录态",
              tint = MochiTheme.colorScheme.onSurfaceVariant,
              size = 18.dp,
            )
          }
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
  Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    TguMochiHeroStage(
      eyebrow = "拼多多身份码",
      headline = "直达 App 身份码",
      subtitle = "跳过首页广告直达拼多多身份码页，不顶掉主号登录态",
      actions = {
        MochiButton(
          onClick = onLaunchApp,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("直达拼多多身份码", maxLines = 1, softWrap = false)
        }
      },
    )
    TguMochiListCard(showDividers = false) {
      TguMochiListRow(
        title = "启用内嵌活码卡片",
        subtitle = "适合小号关联大号手机号使用，网页登录可能与 App 互踢",
        trailing = {
          MochiSwitch(checked = false, onCheckedChange = { if (it) onEnableEmbed() })
        },
      )
    }
  }
}
