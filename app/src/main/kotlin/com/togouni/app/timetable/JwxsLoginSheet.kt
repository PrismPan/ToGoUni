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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.togouni.connector.jwxs.JwxsClient
import com.togouni.connector.jwxs.JwxsLoginChallenge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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

  // Clear stale captcha input automatically whenever a fresh challenge/image arrives.
  LaunchedEffect(challenge?.tokenValue) {
    captcha = ""
  }

  Column(
    modifier = Modifier
      .fillMaxWidth()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = 20.dp)
      .padding(bottom = 28.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Column {
      Text(
        text = "登录天工大教务同步课表与考试",
        style = MaterialTheme.typography.titleLarge,
      )
      Text(
        text = if (developerModeEnabled) {
          "支持教务账号或开发者 Cookie 登录，自动同步本学期课表与考试"
        } else {
          "使用天工大教务账号登录，自动同步本学期课表与考试"
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }

    if (developerModeEnabled) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        FilterChip(
          selected = loginMode == 0,
          onClick = { loginMode = 0 },
          label = { Text("账号登录") },
          leadingIcon = { Icon(Icons.Rounded.Password, contentDescription = null, modifier = Modifier.size(16.dp)) },
        )
        FilterChip(
          selected = loginMode == 1,
          onClick = { loginMode = 1 },
          label = { Text("Cookie 登录") },
          leadingIcon = { Icon(Icons.Rounded.Cookie, contentDescription = null, modifier = Modifier.size(16.dp)) },
        )
      }
    }

    if (!errorMessage.isNullOrBlank()) {
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.size(18.dp),
          )
          Text(
            text = errorMessage,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.weight(1f),
          )
        }
      }
    }

    if (loginMode == 0) {
      OutlinedTextField(
        value = studentId,
        onValueChange = { studentId = it },
        label = { Text("学号") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
      )

      OutlinedTextField(
        value = password,
        onValueChange = { password = it },
        label = { Text("教务密码") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedTextField(
          value = captcha,
          onValueChange = { if (it.length <= 6) captcha = it },
          label = { Text("验证码") },
          singleLine = true,
          modifier = Modifier.weight(1f),
          shape = MaterialTheme.shapes.medium,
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

        Box(
          modifier = Modifier
            .width(124.dp)
            .height(54.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(enabled = !isLoading) {
              captcha = ""
              onRefreshCaptcha()
            },
          contentAlignment = Alignment.Center,
        ) {
          if ((isLoading || captchaBytes != null) && decodedBitmap == null) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
          } else if (decodedBitmap != null) {
            Image(
              bitmap = decodedBitmap,
              contentDescription = "点击刷新验证码",
              contentScale = ContentScale.Fit,
              modifier = Modifier.matchParentSize(),
            )
          } else {
            Icon(
              imageVector = Icons.Rounded.Refresh,
              contentDescription = "刷新验证码",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    } else {
      if (savedCookieHeader.isNotBlank()) {
        val maskedPreview = remember(savedCookieHeader) {
          JwxsClient.maskCookieHeader(savedCookieHeader)
        }
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = "已自动获取本机教务 Cookie",
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
              text = maskedPreview.ifBlank { "JSESSIONID=****" },
              style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
              color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              FilledTonalButton(
                onClick = { rawCookie = savedCookieHeader },
                modifier = Modifier.weight(1f),
              ) {
                Text("一键填入", maxLines = 1)
              }
              OutlinedButton(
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
                modifier = Modifier.weight(1f),
              ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(if (cookieCopied) "已复制" else "复制 Cookie", maxLines = 1)
              }
            }
          }
        }
      }
      OutlinedTextField(
        value = rawCookie,
        onValueChange = { rawCookie = it },
        label = { Text("教务 Cookie（账号登录会自动回填，也可手动粘贴）") },
        placeholder = { Text("例如 JSESSIONID=...；使用「账号登录」成功后将自动提取保存") },
        minLines = 3,
        maxLines = 5,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
      )
    }

    Surface(
      shape = RoundedCornerShape(14.dp),
      color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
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
          Text("保持登录状态（Cookie 续期）", style = MaterialTheme.typography.labelLarge)
          Text(
            text = "在本机加密保存教务 Cookie 并自动续期，减少会话过期",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Switch(checked = keepAliveEnabled, onCheckedChange = onToggleKeepAlive)
      }
    }

    if (loginMode == 0) {
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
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
            Text("本机加密记住学号与密码", style = MaterialTheme.typography.labelLarge)
            Text(
              text = "默认关闭；开启后以 Android Keystore 加密存本机，下次验证码登录免重输密码（关闭即刻销毁）",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Spacer(modifier = Modifier.width(10.dp))
          Switch(
            checked = rememberCredentialsEnabled,
            onCheckedChange = onToggleRememberCredentials,
          )
        }
      }
    }

    Spacer(modifier = Modifier.height(2.dp))

    Button(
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
      modifier = Modifier
        .fillMaxWidth()
        .height(50.dp),
      shape = MaterialTheme.shapes.medium,
    ) {
      if (isLoading) {
        CircularProgressIndicator(
          modifier = Modifier.size(20.dp),
          strokeWidth = 2.dp,
          color = MaterialTheme.colorScheme.onPrimary,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text("正在处理…")
      } else {
        Text(if (loginMode == 0) "登录并同步本学期课表" else "验证 Cookie 并同步课表")
      }
    }
  }
}
