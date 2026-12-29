package com.togouni.app.system

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.togouni.core.designsystem.components.TguMochiDialog
import com.togouni.core.designsystem.icons.TguIconNames
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole

/**
 * Mandatory pre-permission rationale model ensuring every runtime permission prompt
 * is preceded by a clear user-facing intent dialog explaining why it is needed.
 */
enum class TguPermissionRequest(
  val title: String,
  val rationale: String,
  val iconName: String,
) {
  CAMERA_SCAN(
    title = "需要相机权限以扫描二维码与条码",
    rationale = "仅在您主动点击扫一扫时用于本地识别 U 净设备二维码或快递面单条码，绝不拍照留存或上传画面。您也可以选择「暂不授权」并手动输入编码。",
    iconName = TguIconNames.SCAN,
  ),
  BLE_CONTROL(
    title = "需要蓝牙与附近设备权限",
    rationale = "U 净蓝牙机型需要通过低功耗蓝牙与身旁的洗衣机或吹风机控制盒通信并下发授权指令。本权限仅用于近场控制，绝不采集或追踪位置信息。",
    iconName = TguIconNames.UJING_WASHER,
  ),
  NOTIFICATIONS(
    title = "需要通知权限以发送本地提醒",
    rationale = "仅用于在您开启的课程提醒、考试提醒、电费与余额预警、洗涤倒计时及学习通提醒触发时发送本地通知，绝不含任何营销推送。",
    iconName = TguIconNames.BELL,
  ),
  LOCATION_SIGN_IN(
    title = "需要定位权限以完成课堂位置签到",
    rationale = "仅在您主动点击「使用当前定位签到」时读取一次本机真实坐标提交给超星课堂签到，绝不在后台定位，也绝不提供虚拟定位。",
    iconName = TguIconNames.LOCATION,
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
  request: TguPermissionRequest?,
  onConfirm: () -> Unit,
  onDismiss: () -> Unit,
) {
  var retained by remember { mutableStateOf<TguPermissionRequest?>(null) }
  if (request != null) {
    retained = request
  }
  val active = retained
  TguMochiDialog(
    visible = request != null,
    title = active?.title.orEmpty(),
    message = active?.rationale,
    onDismissRequest = onDismiss,
    actions = persistentListOf(
      MochiDialogAction(label = "暂不授权", role = MochiDialogActionRole.Cancel, onClick = onDismiss),
      MochiDialogAction(label = "继续授权", role = MochiDialogActionRole.Primary, onClick = onConfirm),
    ),
  )
}
