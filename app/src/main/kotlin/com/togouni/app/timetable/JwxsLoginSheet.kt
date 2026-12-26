package com.togouni.app.timetable

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.togouni.connector.jwxs.JwxsClient
import com.togouni.connector.jwxs.JwxsLoginChallenge
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListCard
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

@Composable
fun JwxsLoginSheetContent(
  initialStudentId: String,
  challenge: JwxsLoginChallenge?,
  isLoading: Boolean,
  errorMessage: String?,
  keepAliveEnabled: Boolean,
  rememberCredentialsEnabled: Boolean = false,
  rememberedPassword: String = "",
  savedCookieHeader: String = "",
  developerModeEnabled: Boolean = false,
  onToggleKeepAlive: (Boolean) -> Unit,
  onToggleRememberCredentials: (Boolean) -> Unit = {},
  onRefreshCaptcha: () -> Unit,
  onSubmitLogin: (studentId: String, password: String, captcha: String) -> Unit,
  onSubmitCookieLogin: (rawCookie: String) -> Unit,
) {
  var loginMode by remember { mutableIntStateOf(0) } // 0 = 账号验证码, 1 = Cookie 持久登录
  var studentId by remember(initialStudentId) { mutableStateOf(initialStudentId) }
  var password by remember(rememberedPassword, rememberCredentialsEnabled) {
    mutableStateOf(if (rememberCredentialsEnabled) rememberedPassword else "")
  }
  var captcha by remember { mutableStateOf("") }
  var rawCookie by remember(savedCookieHeader) { mutableStateOf(savedCookieHeader) }
  var cookieCopied by remember(savedCookieHeader) { mutableStateOf(false) }
  val context = LocalContext.current

  LaunchedEffect(developerModeEnabled) {
    if (!developerModeEnabled && loginMode != 0) {
      loginMode = 0
    }
  }

  LaunchedEffect(loginMode) {
    if (loginMode == 0 && challenge == null && !isLoading) onRefreshCaptcha()
  }

  LaunchedEffect(challenge?.tokenValue) {
    captcha = ""
  }

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Text(
      text = if (developerModeEnabled) {
        "支持教务账号或开发者 Cookie 登录，自动同步本学期课表与考试"
      } else {
        "使用天工大教务账号登录，自动同步本学期课表与考试"
      },
      style = MochiTheme.textStyles.bodySmall,
      color = MochiTheme.colorScheme.onSurfaceVariant,
    )

    if (developerModeEnabled) {
      MochiSegmentedControl(
        selectedIndex = loginMode,
        onSelect = { loginMode = it },
        items = persistentListOf("账号登录", "Cookie 登录"),
        modifier = Modifier.fillMaxWidth(),
      )
    }

    if (!errorMessage.isNullOrBlank()) {
      MochiSurface(
        shape = MochiRoundedRectangle(14.dp),
        color = MochiTheme.colorScheme.errorContainer,
        contentColor = MochiTheme.colorScheme.onErrorContainer,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          TguIcon(
            name = TguIconNames.ERROR,
            contentDescription = null,
            tint = MochiTheme.colorScheme.onErrorContainer,
            size = 18.dp,
          )
          Text(
            text = errorMessage,
            style = MochiTheme.textStyles.bodyMedium,
            color = MochiTheme.colorScheme.onErrorContainer,
            modifier = Modifier.weight(1f),
          )
        }
      }
    }

    if (loginMode == 0) {
      MochiTextField(
        value = studentId,
        onValueChange = { studentId = it },
        placeholder = "学号",
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
      )

      MochiTextField(
        value = password,
        onValueChange = { password = it },
        placeholder = "教务密码",
        singleLine = true,
        secure = true,
        modifier = Modifier.fillMaxWidth(),
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        MochiTextField(
          value = captcha,
          onValueChange = { if (it.length <= 6) captcha = it },
          placeholder = "验证码",
          singleLine = true,
          modifier = Modifier.weight(1f),
        )

        val captchaBytes = challenge?.captchaBytes
        val bitmapState by produceState<ImageBitmap?>(initialValue = null, key1 = captchaBytes) {
          value = if (captchaBytes == null) {
            null
          } else {
            withContext(Dispatchers.Default) {
              runCatching { BitmapFactory.decodeByteArray(captchaBytes, 0, captchaBytes.size)?.asImageBitmap() }.getOrNull()
            }
          }
        }
        val decodedBitmap = bitmapState

        MochiSurface(
          shape = MochiRoundedRectangle(14.dp),
          color = MochiTheme.colorScheme.surfaceContainerHighest,
          contentColor = MochiTheme.colorScheme.onSurfaceVariant,
          onClick = if (!isLoading) {
            {
              captcha = ""
              onRefreshCaptcha()
            }
          } else {
            null
          },
          modifier = Modifier
            .width(124.dp)
            .height(50.dp),
        ) {
          Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
          ) {
            if ((isLoading || captchaBytes != null) && decodedBitmap == null) {
              MochiProgressRing(progress = null, size = 20.dp, strokeWidth = 2.dp)
            } else if (decodedBitmap != null) {
              Image(
                bitmap = decodedBitmap,
                contentDescription = "点击刷新验证码",
                contentScale = ContentScale.Fit,
                modifier = Modifier.matchParentSize(),
              )
            } else {
              TguIcon(
                name = TguIconNames.REFRESH,
                contentDescription = "刷新验证码",
                tint = MochiTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    } else {
      if (savedCookieHeader.isNotBlank()) {
        val maskedPreview = remember(savedCookieHeader) {
          JwxsClient.maskCookieHeader(savedCookieHeader)
        }
        MochiSurface(
          shape = MochiRoundedRectangle(14.dp),
          color = MochiTheme.colorScheme.secondaryContainer,
          contentColor = MochiTheme.colorScheme.onSecondaryContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = "已自动获取本机教务 Cookie",
              style = MochiTheme.textStyles.labelLarge,
              color = MochiTheme.colorScheme.onSecondaryContainer,
            )
            Text(
              text = maskedPreview.ifBlank { "JSESSIONID=****" },
              style = MochiTheme.textStyles.bodySmall.copy(fontFamily = FontFamily.Monospace),
              color = MochiTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              MochiButton(
                onClick = { rawCookie = savedCookieHeader },
                style = MochiButtonStyle.Tonal,
                modifier = Modifier.weight(1f),
              ) {
                Text("一键填入", maxLines = 1)
              }
              MochiButton(
                onClick = {
                  val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                  val clip = ClipData.newPlainText("jwxs_cookie", savedCookieHeader).apply {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                      description.extras = PersistableBundle().apply {
                        putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                      }
                    }
                  }
                  cm.setPrimaryClip(clip)
                  cookieCopied = true
                },
                style = MochiButtonStyle.Tonal,
                modifier = Modifier.weight(1f),
              ) {
                Text(if (cookieCopied) "已复制" else "复制 Cookie", maxLines = 1, softWrap = false)
              }
            }
          }
        }
      }
      MochiTextField(
        value = rawCookie,
        onValueChange = { rawCookie = it },
        placeholder = "教务 Cookie（例如 JSESSIONID=...）",
        singleLine = false,
        maxLines = 5,
        modifier = Modifier.fillMaxWidth(),
      )
    }

    TguMochiListCard(showDividers = false) {
      TguMochiListRow(
        title = "保持登录状态（Cookie 续期）",
        subtitle = "在本机加密保存教务 Cookie 并自动续期，减少会话过期",
        trailing = {
          MochiSwitch(checked = keepAliveEnabled, onCheckedChange = onToggleKeepAlive)
        },
      )
      if (loginMode == 0) {
        TguMochiListRow(
          title = "本机加密记住学号与密码",
          subtitle = "默认关闭；开启后以 Android Keystore 加密存本机（关闭即刻销毁）",
          trailing = {
            MochiSwitch(
              checked = rememberCredentialsEnabled,
              onCheckedChange = onToggleRememberCredentials,
            )
          },
        )
      }
    }

    Spacer(modifier = Modifier.height(2.dp))

    MochiButton(
      onClick = {
        if (loginMode == 0) {
          onSubmitLogin(studentId, password, captcha)
        } else {
          onSubmitCookieLogin(rawCookie)
        }
      },
      enabled = !isLoading && if (loginMode == 0) {
        studentId.isNotBlank() && password.isNotBlank() && captcha.isNotBlank() && challenge != null
      } else {
        rawCookie.contains('=')
      },
      modifier = Modifier.fillMaxWidth(),
    ) {
      if (isLoading) {
        MochiProgressRing(progress = null, size = 18.dp, strokeWidth = 2.dp)
        Spacer(modifier = Modifier.width(8.dp))
        Text("正在处理…")
      } else {
        Text(if (loginMode == 0) "登录并同步本学期课表" else "验证 Cookie 并同步课表")
      }
    }
  }
}
