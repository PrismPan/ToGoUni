package com.togouni.core.designsystem.icons

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import ui.feice.mochi.icons.LocalMochiIconStyle
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiLucideDefaults
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.theme.LocalContentColor

/**
 * Central semantic Lucide icon name registry for ToGoUni.
 * Replaces `androidx.compose.material:material-icons-extended` with `io.github.feice11:mochi-icons`.
 */
object TguIconNames {
  // Root navigation
  const val TODAY = "sun"
  const val TIMETABLE = "calendar-days"
  const val CAMPUS = "layout-grid"
  const val SETTINGS = "settings"

  // Common chrome & actions
  const val BACK = "chevron-left"
  const val CHEVRON_RIGHT = "chevron-right"
  const val CHEVRON_DOWN = "chevron-down"
  const val CHEVRON_UP = "chevron-up"
  const val CLOSE = "x"
  const val MORE = "ellipsis"
  const val REFRESH = "refresh-cw"
  const val SEARCH = "search"
  const val ADD = "plus"
  const val CHECK = "check"
  const val CHECK_CIRCLE = "circle-check"
  const val COPY = "copy"
  const val EDIT = "pencil"
  const val DELETE = "trash-2"
  const val BACKSPACE = "delete"
  const val SHARE = "share-2"
  const val EXTERNAL_LINK = "external-link"
  const val GLOBE = "globe"
  const val INFO = "info"
  const val HELP = "circle-help"
  const val WARNING = "triangle-alert"
  const val ERROR = "circle-alert"
  const val SHIELD_OK = "shield-check"
  const val SHIELD_WARN = "shield-alert"
  const val SHIELD_ERROR = "shield-x"
  const val SWAP = "arrow-left-right"
  const val SORT = "arrow-up-down"
  const val SLIDERS = "sliders-horizontal"
  const val RESET = "rotate-ccw"
  const val PIN = "pin"
  const val LOGOUT = "log-out"
  const val BUG = "bug"
  const val BLUETOOTH = "bluetooth"
  const val CLOUD_UPLOAD = "cloud-upload"
  const val RADAR = "radar"
  const val TIMER = "timer"
  const val TROPHY = "trophy"
  const val BELL_OFF = "bell-off"
  const val ARCHIVE = "archive"
  const val RESTORE = "rotate-ccw"
  const val PASTE = "clipboard-paste"
  const val MAXIMIZE = "maximize-2"
  const val KEYBOARD = "keyboard"
  const val SHIELD = "shield"
  const val SMARTPHONE = "smartphone"
  const val STOP = "square"
  const val ERASER = "eraser"
  const val AUTO_SYNC = "refresh-ccw"
  const val SYNC_OFF = "circle-slash"
  const val LINK = "link"
  const val LOGIN = "log-in"
  const val BOOKMARK = "bookmark"

  // Campus services
  const val CAMPUS_CARD = "credit-card"
  const val CARD_OFF = "credit-card"
  const val WALLET = "wallet"
  const val RECEIPT = "receipt-text"
  const val UTENSILS = "utensils"
  const val SHOPPING_BAG = "shopping-bag"
  const val PAY_CODE = "qr-code"
  const val AUTH_CODE = "id-card"
  const val SCAN = "scan-line"
  const val ELECTRICITY = "zap"
  const val HOME_BUILDING = "building-2"
  const val LAYERS = "layers"
  const val SEAT = "armchair"
  const val STATS = "chart-column"
  const val TREND = "trending-up"
  const val CALCULATOR = "calculator"
  const val JWXS = "graduation-cap"
  const val FREE_CLASSROOM = "door-open"
  const val EXAM = "clipboard-check"
  const val TICKET = "ticket"
  const val PLAN = "book-open-check"
  const val KEY = "key-round"
  const val COOKIE = "cookie"
  const val UJING_WASHER = "washing-machine"
  const val UJING_WATER = "droplet"
  const val UJING_SHOWER = "shower-head"
  const val UJING_DRYER = "wind"
  const val CHAOXING_TODO = "list-todo"
  const val CHAOXING_LIBRARY = "library"
  const val CHAOXING_COURSE = "book-open"
  const val CHAOXING_SIGNIN = "map-pin-check"
  const val CAMPAIGN = "megaphone"
  const val SEND = "send"
  const val PAPERCLIP = "paperclip"
  const val UPLOAD = "upload"
  const val FILE_TEXT = "file-text"
  const val PLAY_CIRCLE = "circle-play"
  const val MUSIC = "music"
  const val IMAGE = "image"
  const val ARCHIVE_ZIP = "file-archive"
  const val PRESENTATION = "presentation"
  const val ZOOM_IN = "zoom-in"
  const val ZOOM_OUT = "zoom-out"
  const val FIT_SCREEN = "minimize-2"
  const val MAP = "map"
  const val GESTURE = "hand"
  const val PIN_CODE = "hash"
  const val LOCATE_FIXED = "locate-fixed"
  const val CLIPBOARD_LIST = "clipboard-list"
  const val PARCEL = "package"
  const val PARCEL_WAYBILL = "truck"

  // Settings, device & utility
  const val PALETTE = "palette"
  const val MOON = "moon"
  const val BELL = "bell"
  const val BACKUP = "hard-drive-download"
  const val BIOMETRIC = "fingerprint"
  const val FLASHLIGHT = "flashlight"
  const val FLASHLIGHT_OFF = "flashlight-off"
  const val LOCK = "lock"
  const val EYE = "eye"
  const val EYE_OFF = "eye-off"
  const val CLOCK = "clock"
  const val LOCATION = "map-pin"
}

/**
 * Renders a semantic ToGoUni icon backed by [MochiLucideIcon].
 */
@Composable
fun TguIcon(
  name: String,
  contentDescription: String?,
  modifier: Modifier = Modifier,
  size: Dp = MochiLucideDefaults.Size,
  tint: Color = LocalContentColor.current,
  style: MochiIconStyle = LocalMochiIconStyle.current,
) {
  MochiLucideIcon(
    name = name,
    modifier = modifier,
    style = style,
    tint = tint,
    size = size,
    contentDescription = contentDescription,
  )
}
