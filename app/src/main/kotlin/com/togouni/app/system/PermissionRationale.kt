package com.togouni.app.system

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.content.ContextCompat

/**
 * Mandatory pre-permission rationale model ensuring every runtime permission prompt
 * is preceded by a clear user-facing intent dialog explaining why it is needed.
 */
enum class TguPermissionRequest(
  val title: String,
  val rationale: String,
  val icon: ImageVector,
) {
  CAMERA_SCAN(
    title = "需要相机权限以扫描设备二维码",
    rationale = "仅在您主动点击扫一扫时用于本地识别 U 净洗衣机、饮水机或吹风机机身二维码，绝不拍照留存或上传画面。您也可以选择「暂不」并手动粘贴设备码。",
    icon = Icons.Rounded.QrCodeScanner,
  ),
  BLE_CONTROL(
    title = "需要蓝牙 / 附近设备权限以启动机器",
    rationale = "U 净蓝牙机型需要通过低功耗蓝牙（BLE）与身旁的洗衣机或吹风机控制盒通信并下发云端授权指令。本权限仅用于近场控制，绝不用于采集或追踪您的位置信息。",
    icon = Icons.Rounded.Bluetooth,
  ),
  NOTIFICATIONS(
    title = "需要通知权限以发送校园本地提醒",
    rationale = "仅用于在您开启的课程通知、双平台考试通知、电费/U 净低余额预警、洗涤完成倒计时及学习通签到/临近 DDL 提醒触发时发送本地通知，绝不含任何营销推送或后台广告。",
    icon = Icons.Rounded.NotificationsActive,
  ),
  LOCATION_SIGN_IN(
    title = "需要定位权限以完成课堂位置签到",
    rationale = "仅在您主动点击「使用当前定位签到」时读取一次本机真实坐标提交给超星课堂签到，绝不在后台定位，也绝不提供虚拟定位。",
    icon = Icons.Rounded.MyLocation,
  );

  fun requiredPermissions(): Array<String> = when (this) {
    CAMERA_SCAN -> arrayOf(Manifest.permission.CAMERA)
    BLE_CONTROL -> arrayOf(
      Manifest.permission.BLUETOOTH_SCAN,
      Manifest.permission.BLUETOOTH_CONNECT,
    )
    NOTIFICATIONS -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      arrayOf(Manifest.permission.POST_NOTIFICATIONS)
    } else {
      emptyArray()
    }
    LOCATION_SIGN_IN -> arrayOf(
      Manifest.permission.ACCESS_FINE_LOCATION,
      Manifest.permission.ACCESS_COARSE_LOCATION,
    )
  }

  fun isGranted(context: Context): Boolean {
    val perms = requiredPermissions()
    if (perms.isEmpty()) return true
    return perms.all { perm ->
      ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
    }
  }
}

@Composable
fun PermissionRationaleDialog(
  request: TguPermissionRequest,
  onConfirm: () -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = {
      Icon(
        imageVector = request.icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
      )
    },
    title = {
      Text(text = request.title, style = MaterialTheme.typography.titleLarge)
    },
    text = {
      Text(
        text = request.rationale,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    },
    confirmButton = {
      TextButton(onClick = onConfirm) {
        Text("继续授权")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("暂不授权")
      }
    },
    shape = MaterialTheme.shapes.large,
  )
}
