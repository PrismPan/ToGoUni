package com.togouni.app.timetable

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.togouni.app.hub.JwxsAcademicState
import com.togouni.app.hub.TguHubUiState
import com.togouni.core.designsystem.components.DynamicHealthShieldIcon
import com.togouni.core.designsystem.components.ShieldHealthState
import com.togouni.core.designsystem.components.TguMochiConfirmDialog
import com.togouni.core.designsystem.components.TguMochiFilterDropdown
import com.togouni.core.designsystem.components.TguMochiIconDropdown
import com.togouni.core.designsystem.components.TguMochiLazySheet
import com.togouni.core.designsystem.components.TguMochiListCard
import com.togouni.core.designsystem.components.TguMochiListPickerRow
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiSecondaryScaffold
import com.togouni.core.designsystem.components.TguMochiSheet
import com.togouni.core.designsystem.components.TguMochiTabScaffold
import com.togouni.core.designsystem.components.TguTopBar
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.theme.TguMochiRoot
import com.togouni.core.model.JwxsFreeClassroom
import com.togouni.core.model.TiangongFreeClassroomZone
import kotlin.math.abs
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import ui.feice.mochi.anim.LocalMochiReduceMotion
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupDropdownItem
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.basic.Text

class JwxsFreeClassroomRenderTest {

  @get:Rule
  val composeRule = createAndroidComposeRule<ComponentActivity>()

  private fun sampleRooms(): List<JwxsFreeClassroom> = buildList {
    for (floor in 1..4) {
      for (idx in 1..17) {
        val roomNo = "D${floor}${idx.toString().padStart(2, '0')}"
        add(
          JwxsFreeClassroom(
            campusName = "东区",
            buildingName = "第二公共教学楼",
            classroomName = roomNo,
            seatCount = 120,
            roomType = "多媒体教室",
            freePeriodsMask = "0000111100",
          ),
        )
      }
    }
  }

  @Test
  fun jwxsFreeClassroom_withCachedMultiFloorRooms_rendersSearchAndDropdownWithoutCrash() {
    val rooms = sampleRooms()
    val state = TguHubUiState(
      currentWeek = 17,
      totalWeeks = 18,
      jwxsDefaultFreeZone = TiangongFreeClassroomZone.SECOND_PUBLIC.key,
      jwxsAcademic = JwxsAcademicState(
        freeClassrooms = rooms,
        freeClassroomsLoadedZone = TiangongFreeClassroomZone.SECOND_PUBLIC.key,
        selectedFreeZone = TiangongFreeClassroomZone.SECOND_PUBLIC.key,
        freeClassroomsQueried = true,
        freeClassroomsFromCache = true,
        freeClassroomsSlotLabel = "此刻有空 · 此刻及下节（第 5–6 节）",
        freeClassroomsCacheHint = "当前展示今日 12:01 缓存数据（教务登录态已过期，无需重登亦可查楼层与节次）",
      ),
    )

    val subTabs = persistentListOf(
      MochiTabItem(label = "成绩", icon = { TguIcon(name = TguIconNames.JWXS, contentDescription = null) }),
      MochiTabItem(label = "空教室", icon = { TguIcon(name = TguIconNames.FREE_CLASSROOM, contentDescription = null) }),
    )

    composeRule.setContent {
      TguMochiRoot(performanceTier = VisualPerformanceTier.HIGH) {
        TguMochiSecondaryScaffold(
          title = "教务系统",
          subtitle = "2026-2027-1-1",
          onNavigateBack = {},
          subTabs = subTabs,
          selectedSubTabIndex = 1,
          enableBackdropSampling = true,
          trailingActions = {
            MochiBarGroup {
              MochiBarGroupItem(onClick = {}, contentKey = "test.refresh") {
                TguIcon(name = TguIconNames.REFRESH, contentDescription = "刷新")
              }
            }
          },
        ) { bottomClearance ->
          JwxsFreeClassroomSection(
            state = state,
            bottomContentPadding = bottomClearance,
            onQueryNow = { _, _ -> },
            onQueryFiltered = { _, _, _, _, _, _ -> },
          )
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithText("68 间空闲").assertExists()

    // Exercise floor filter tab bar
    composeRule.onNodeWithText("1层 (17)").performClick()
    composeRule.waitForIdle()

    // Exercise TguMochiFilterPopover (MochiPopoverButton via MochiPageMenuHost Liquid Glass)
    composeRule.onNodeWithText("此刻有空 第", substring = true).performClick()
    composeRule.waitUntil(timeoutMillis = 3_000L) {
      runCatching { composeRule.onNodeWithText("点两段可连选区间").assertExists(); true }.getOrDefault(false)
    }
    composeRule.onNodeWithText("查询第", substring = true).performClick()
    Thread.sleep(450L)
    composeRule.waitForIdle()

    // Exercise TguMochiFilterDropdown (MochiDropdown via MochiPageMenuHost Liquid Glass)
    composeRule.onNodeWithText("连空优先").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("按教室号").performClick()
    composeRule.waitForIdle()

    // Exercise MochiSearchBar typing under HIGH Liquid Glass tier (previously SIGSEGV in libhwui.so)
    composeRule.onNode(hasSetTextAction()).performClick()
    composeRule.waitForIdle()
    composeRule.onNode(hasSetTextAction()).performTextInput("D101")
    composeRule.waitForIdle()
    composeRule.onNodeWithText("120座", substring = true).assertExists()

    // Exercise zone switching
    composeRule.onNodeWithText("北区").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("其他").performClick()
    composeRule.waitForIdle()
  }

  @Test
  fun tguMochiSheet_withSearchBarAndPickerDropdown_rendersWithoutRenderNodeCycleCrash() {
    composeRule.setContent {
      TguMochiRoot(performanceTier = VisualPerformanceTier.HIGH) {
        var sheetVisible by remember { mutableStateOf(true) }
        var query by remember { mutableStateOf("") }
        var selectedOption by remember { mutableIntStateOf(0) }
        TguMochiSheet(
          visible = sheetVisible,
          title = "测试抽屉",
          onDismiss = { sheetVisible = false },
        ) {
          MochiSearchBar(
            query = query,
            onQueryChange = { query = it },
            placeholder = "筛选测试项",
            modifier = Modifier.fillMaxWidth(),
          )
          TguMochiListCard {
            TguMochiListPickerRow(
              title = "排序方式",
              options = persistentListOf("默认排序", "按名称", "按空闲数"),
              selectedIndex = selectedOption,
              onSelect = { selectedOption = it },
            )
          }
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithText("测试抽屉").assertExists()
    composeRule.onNode(hasSetTextAction()).performClick()
    composeRule.waitForIdle()
    composeRule.onNode(hasSetTextAction()).performTextInput("东苑")
    composeRule.waitForIdle()
    composeRule.onNodeWithText("默认排序").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("按空闲数").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("按空闲数").assertExists()
  }

  @Test
  fun tguTopBar_shieldAndBarGroup_matchOpticalSizeAndOpenSheetWithoutCrash() {
    val tabs = persistentListOf(
      MochiTabItem(label = "今日", icon = { TguIcon(name = TguIconNames.TODAY, contentDescription = null) }),
      MochiTabItem(label = "课表", icon = { TguIcon(name = TguIconNames.TIMETABLE, contentDescription = null) }),
    )

    composeRule.setContent {
      TguMochiRoot(performanceTier = VisualPerformanceTier.HIGH) {
        var selectedTab by remember { mutableIntStateOf(0) }
        var showSheet by remember { mutableStateOf(false) }
        var query by remember { mutableStateOf("") }

        TguMochiTabScaffold(
          items = tabs,
          selectedIndex = selectedTab,
          onSelect = { selectedTab = it },
          topBar = {
            TguTopBar(
              title = "今日",
              trailingActions = {
                Row(
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  DynamicHealthShieldIcon(
                    state = ShieldHealthState.OK,
                    onClick = { showSheet = true },
                    modifier = Modifier.testTag("top_shield"),
                  )
                  MochiBarGroup(modifier = Modifier.testTag("top_bar_group")) {
                    MochiBarGroupItem(onClick = {}, contentKey = "today.customize") {
                      TguIcon(name = TguIconNames.SLIDERS, contentDescription = "自定义主页摘要")
                    }
                    MochiBarGroupItem(onClick = {}, contentKey = "today.help") {
                      TguIcon(name = TguIconNames.HELP, contentDescription = "今日页帮助")
                    }
                  }
                }
              },
            )
          },
        ) {
          Column(
            modifier = Modifier
              .fillMaxSize()
              .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            MochiSearchBar(
              query = query,
              onQueryChange = { query = it },
              placeholder = "主页搜索验证",
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }

        TguMochiSheet(
          visible = showSheet,
          title = "连接状态诊断",
          onDismiss = { showSheet = false },
        ) {
          MochiSearchBar(
            query = query,
            onQueryChange = { query = it },
            placeholder = "诊断筛选",
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }
    }

    composeRule.waitForIdle()
    val shieldBounds = composeRule.onNodeWithTag("top_shield").getUnclippedBoundsInRoot()
    val groupBounds = composeRule.onNodeWithTag("top_bar_group").getUnclippedBoundsInRoot()

    // Optical size parity: DynamicHealthShieldIcon and MochiBarGroup both align on 44.dp bar height.
    assertTrue(
      "Expected shield height ~44.dp (got ${shieldBounds.height}), group height ${groupBounds.height}",
      abs(shieldBounds.height.value - groupBounds.height.value) <= 2f,
    )
    assertTrue(
      "Expected shield width ~44.dp (got ${shieldBounds.width})",
      shieldBounds.width.value in 42f..48f,
    )
    assertTrue(
      "Expected shield top/bottom aligned with MochiBarGroup (shield=${shieldBounds.top}..${shieldBounds.bottom}, group=${groupBounds.top}..${groupBounds.bottom})",
      abs(shieldBounds.top.value - groupBounds.top.value) <= 2f,
    )

    // Clicking DynamicHealthShieldIcon opens TguMochiSheet cleanly with zero RenderNode cycle crash.
    composeRule.onNodeWithContentDescription("服务状态：正常").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("连接状态诊断").assertExists()
  }

  @Test
  fun tguMochiSecondaryScaffold_togglingBackdropSampling_preservesContentStateAndMenuSafety() {
    val subTabs = persistentListOf(
      MochiTabItem(label = "取件", icon = { TguIcon(name = TguIconNames.PARCEL, contentDescription = null) }),
      MochiTabItem(label = "身份码", icon = { TguIcon(name = TguIconNames.PARCEL, contentDescription = null) }),
      MochiTabItem(label = "物流", icon = { TguIcon(name = TguIconNames.INFO, contentDescription = null) }),
    )
    val overflowItems = persistentListOf(
      MochiItem(label = "配置入口"),
      MochiItem(label = "刷新状态"),
    )
    val mountCount = intArrayOf(0)
    var latestSelectedPlatform = ""

    composeRule.setContent {
      TguMochiRoot(performanceTier = VisualPerformanceTier.HIGH) {
        var selectedTab by remember { mutableIntStateOf(0) }
        var overflowExpanded by remember { mutableStateOf(false) }
        var searchQuery by remember { mutableStateOf("") }
        var sortIdx by remember { mutableIntStateOf(0) }

        TguMochiSecondaryScaffold(
          title = "校园快递",
          onNavigateBack = {},
          subTabs = subTabs,
          selectedSubTabIndex = selectedTab,
          onSelectSubTab = { selectedTab = it },
          enableBackdropSampling = selectedTab != 1,
          trailingActions = {
            MochiBarGroup {
              MochiBarGroupDropdownItem(
                expanded = overflowExpanded,
                onExpandedChange = { overflowExpanded = it },
                items = overflowItems,
                onItemClick = { overflowExpanded = false },
                contentKey = "parcel.test.more",
              ) {
                TguIcon(name = TguIconNames.MORE, contentDescription = "更多操作")
              }
            }
          },
        ) {
          // Simulates ParcelHubContent's remember { mutableStateOf(InlineIdentityTab.TAOBAO) }
          val mountedOnce = remember {
            mountCount[0] += 1
            true
          }
          assertTrue(mountedOnce)
          var selectedPlatform by remember { mutableStateOf("TAOBAO") }
          latestSelectedPlatform = selectedPlatform

          Column(
            modifier = Modifier
              .fillMaxSize()
              .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Text(text = "platform=$selectedPlatform,tab=$selectedTab")
            MochiButton(
              onClick = {
                selectedPlatform = "JD"
                selectedTab = 1
              },
            ) {
              Text("跳京东身份码")
            }
            if (selectedTab != 1) {
              MochiSearchBar(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                placeholder = "搜索包裹",
                modifier = Modifier.fillMaxWidth(),
              )
              TguMochiFilterDropdown(
                options = persistentListOf("全部状态", "待取件"),
                selectedIndex = sortIdx,
                onSelect = { sortIdx = it },
                modifier = Modifier.fillMaxWidth(),
              )
            }
          }
        }
      }
    }

    composeRule.waitForIdle()
    assertEquals("Expected single mount on Tab 0", 1, mountCount[0])

    // Jump from Tab 0 (enableBackdropSampling=true) -> Tab 1 (enableBackdropSampling=false)
    composeRule.onNodeWithText("跳京东身份码").performClick()
    composeRule.waitForIdle()
    assertEquals("Switching enableBackdropSampling must NOT remount content", 1, mountCount[0])
    assertEquals("JD", latestSelectedPlatform)
    composeRule.onNodeWithText("platform=JD,tab=1").assertExists()

    // Open & dismiss top-bar dropdown while enableBackdropSampling=false (WebView-safe mode)
    composeRule.onNodeWithContentDescription("更多操作").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("配置入口").performClick()
    composeRule.waitForIdle()

    // Switch Tab 1 (false) -> Tab 2 (true) and verify state + MochiSearchBar + MochiDropdown
    composeRule.onNodeWithContentDescription("物流").performClick()
    composeRule.waitForIdle()
    assertEquals("Switching back to enableBackdropSampling=true must NOT remount", 1, mountCount[0])
    composeRule.onNodeWithText("platform=JD,tab=2").assertExists()
    composeRule.onNode(hasSetTextAction()).performClick()
    composeRule.waitForIdle()
    composeRule.onNode(hasSetTextAction()).performTextInput("SF")
    composeRule.waitForIdle()
    composeRule.onNodeWithText("全部状态").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("待取件").performClick()
    composeRule.waitForIdle()
  }

  @Test
  fun tguMochiLazySheet_andReduceMotionTabScaffold_andWarningShield_renderCleanly() {
    val tabs = persistentListOf(
      MochiTabItem(label = "今日", icon = { TguIcon(name = TguIconNames.TODAY, contentDescription = null) }),
      MochiTabItem(label = "服务", icon = { TguIcon(name = TguIconNames.CAMPUS, contentDescription = null) }),
    )

    composeRule.setContent {
      TguMochiRoot(performanceTier = VisualPerformanceTier.BALANCED) {
        CompositionLocalProvider(LocalMochiReduceMotion provides true) {
          var selectedTab by remember { mutableIntStateOf(0) }
          var showLazySheet by remember { mutableStateOf(false) }
          var filterIdx by remember { mutableIntStateOf(0) }
          var sheetQuery by remember { mutableStateOf("") }
          var sheetOption by remember { mutableIntStateOf(0) }

          TguMochiTabScaffold(
            items = tabs,
            selectedIndex = selectedTab,
            onSelect = { selectedTab = it },
            topBar = {
              TguTopBar(
                title = "今日",
                trailingActions = {
                  Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    DynamicHealthShieldIcon(
                      state = ShieldHealthState.WARNING,
                      onClick = { showLazySheet = true },
                      modifier = Modifier.testTag("warn_shield"),
                    )
                    MochiBarGroup(modifier = Modifier.testTag("warn_group")) {
                      MochiBarGroupItem(onClick = {}, contentKey = "warn.help") {
                        TguIcon(name = TguIconNames.HELP, contentDescription = "帮助")
                      }
                    }
                  }
                },
              )
            },
          ) {
            Column(
              modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              TguMochiFilterDropdown(
                options = persistentListOf("全部", "仅告警"),
                selectedIndex = filterIdx,
                onSelect = { filterIdx = it },
                modifier = Modifier.fillMaxWidth(),
              )
            }
          }

          TguMochiLazySheet(
            visible = showLazySheet,
            title = "延迟列表抽屉",
            onDismiss = { showLazySheet = false },
          ) {
            item(key = "lazy_search") {
              MochiSearchBar(
                query = sheetQuery,
                onQueryChange = { sheetQuery = it },
                placeholder = "抽屉搜索",
                modifier = Modifier.fillMaxWidth(),
              )
            }
            item(key = "lazy_picker") {
              TguMochiListCard {
                TguMochiListPickerRow(
                  title = "筛选模式",
                  options = persistentListOf("默认", "优先"),
                  selectedIndex = sheetOption,
                  onSelect = { sheetOption = it },
                )
              }
            }
          }
        }
      }
    }

    composeRule.waitForIdle()
    val shieldBounds = composeRule.onNodeWithTag("warn_shield").getUnclippedBoundsInRoot()
    val groupBounds = composeRule.onNodeWithTag("warn_group").getUnclippedBoundsInRoot()
    assertTrue(
      "WARNING shield must match MochiBarGroup height (shield=${shieldBounds.height}, group=${groupBounds.height})",
      abs(shieldBounds.height.value - groupBounds.height.value) <= 2f,
    )

    // Exercise MochiPageMenuHost dropdown inside reduce-motion fallback TguMochiTabScaffold
    composeRule.onNodeWithText("全部").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("仅告警").performClick()
    composeRule.waitForIdle()

    // Open TguMochiLazySheet and exercise MochiSearchBar + TguMochiListPickerRow
    composeRule.onNodeWithContentDescription("服务状态：需注意").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("延迟列表抽屉").assertExists()
    composeRule.onNode(hasSetTextAction()).performClick()
    composeRule.waitForIdle()
    composeRule.onNode(hasSetTextAction()).performTextInput("测试")
    composeRule.waitForIdle()
    composeRule.onNodeWithText("默认").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("优先").performClick()
    composeRule.waitForIdle()
  }

  @Test
  fun unifiedLiquidGlassPopupsAndSheets_alongsideSearchBar_zeroRenderNodeCycle() {
    composeRule.setContent {
      TguMochiRoot(performanceTier = VisualPerformanceTier.HIGH) {
        var query by remember { mutableStateOf("") }
        var sortIdx by remember { mutableIntStateOf(0) }
        var rowMenuOpen by remember { mutableStateOf(false) }
        var showConfirm by remember { mutableStateOf(false) }
        var showSheet by remember { mutableStateOf(false) }
        var sheetPick by remember { mutableIntStateOf(0) }

        TguMochiSecondaryScaffold(
          title = "U 净校园生活",
          onNavigateBack = {},
          enableBackdropSampling = true,
        ) {
          Column(
            modifier = Modifier
              .fillMaxSize()
              .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            MochiSearchBar(
              query = query,
              onQueryChange = { query = it },
              placeholder = "搜设备",
              modifier = Modifier.fillMaxWidth(),
            )
            TguMochiFilterDropdown(
              options = persistentListOf("连空优先", "按教室号"),
              selectedIndex = sortIdx,
              onSelect = { sortIdx = it },
              modifier = Modifier.fillMaxWidth(),
            )
            TguMochiListCard {
              TguMochiListRow(
                title = "东5吹风机-1 · 01号电吹风",
                subtitle = "点击重连",
                trailing = {
                  TguMochiIconDropdown(
                    expanded = rowMenuOpen,
                    onExpandedChange = { rowMenuOpen = it },
                    items = persistentListOf(
                      MochiItem(label = "编辑备注"),
                      MochiItem(label = "删除设备", destructive = true),
                    ),
                    onItemClick = { idx ->
                      rowMenuOpen = false
                      if (idx == 0) showSheet = true else showConfirm = true
                    },
                    modifier = Modifier.testTag("row_more_menu"),
                  ) {
                    TguIcon(name = TguIconNames.MORE, contentDescription = "设备操作")
                  }
                },
              )
            }
          }

          TguMochiSheet(
            visible = showSheet,
            title = "一键智能选座",
            onDismiss = { showSheet = false },
          ) {
            TguMochiListCard {
              TguMochiListPickerRow(
                title = "预约时长",
                options = persistentListOf("2小时", "4小时"),
                selectedIndex = sheetPick,
                onSelect = { sheetPick = it },
              )
            }
          }

          TguMochiConfirmDialog(
            visible = showConfirm,
            title = "删除设备",
            message = "确认移除此常用设备吗？",
            confirmLabel = "确认删除",
            destructive = true,
            onConfirm = { showConfirm = false },
            onDismissRequest = { showConfirm = false },
          )
        }
      }
    }

    composeRule.waitForIdle()
    // 1. Type into MochiSearchBar under HIGH tier
    composeRule.onNode(hasSetTextAction()).performClick()
    composeRule.waitForIdle()
    composeRule.onNode(hasSetTextAction()).performTextInput("01")
    composeRule.waitForIdle()

    // 2. Open Liquid Glass TguMochiFilterDropdown
    composeRule.onNodeWithText("连空优先").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("按教室号").performClick()
    composeRule.waitUntil(timeoutMillis = 3_000L) {
      runCatching { composeRule.onNodeWithText("连空优先").assertDoesNotExist(); true }.getOrDefault(false)
    }
    Thread.sleep(450L)
    composeRule.waitForIdle()

    // 3. Open Liquid Glass TguMochiIconDropdown -> open Liquid Glass TguMochiSheet -> open inner picker
    composeRule.onNodeWithTag("row_more_menu", useUnmergedTree = true).performClick()
    composeRule.waitUntil(timeoutMillis = 3_000L) {
      runCatching { composeRule.onNodeWithText("编辑备注").assertExists(); true }.getOrDefault(false)
    }
    composeRule.onNodeWithText("编辑备注").performClick()
    composeRule.waitUntil(timeoutMillis = 3_000L) {
      runCatching { composeRule.onNodeWithText("一键智能选座").assertExists(); true }.getOrDefault(false)
    }
    composeRule.onNodeWithText("2小时").performClick()
    composeRule.waitUntil(timeoutMillis = 3_000L) {
      runCatching { composeRule.onNodeWithText("4小时").assertExists(); true }.getOrDefault(false)
    }
    composeRule.onNodeWithText("4小时").performClick()
    Thread.sleep(450L)
    composeRule.waitForIdle()
    composeRule.onNodeWithContentDescription("关闭").performClick()
    Thread.sleep(500L)
    composeRule.waitForIdle()

    // 4. Open Liquid Glass TguMochiConfirmDialog and dismiss
    composeRule.onNodeWithTag("row_more_menu", useUnmergedTree = true).performClick()
    composeRule.waitUntil(timeoutMillis = 3_000L) {
      runCatching { composeRule.onNodeWithText("删除设备").assertExists(); true }.getOrDefault(false)
    }
    composeRule.onNodeWithText("删除设备").performClick()
    composeRule.waitUntil(timeoutMillis = 3_000L) {
      runCatching { composeRule.onNodeWithText("确认删除").assertExists(); true }.getOrDefault(false)
    }
    composeRule.onNodeWithText("确认删除").performClick()
    Thread.sleep(450L)
    composeRule.waitForIdle()
  }

  @Test
  fun tguMochiSecondaryScaffold_animatedSubTabBarToggle_transitionsSmoothlyUnderHighGlass() {
    val subTabs = persistentListOf(
      MochiTabItem(label = "待办", icon = { TguIcon(name = TguIconNames.CHAOXING_TODO, contentDescription = null) }),
      MochiTabItem(label = "选座", icon = { TguIcon(name = TguIconNames.SEAT, contentDescription = null) }),
    )
    var inSubPage by mutableStateOf(false)

    composeRule.setContent {
      TguMochiRoot(performanceTier = VisualPerformanceTier.HIGH) {
        TguMochiSecondaryScaffold(
          title = if (inSubPage) "文学借阅区" else "超星学习通",
          subtitle = if (inSubPage) "二楼 · 07:30–22:00" else "网页登录",
          onNavigateBack = { if (inSubPage) inSubPage = false },
          subTabs = subTabs,
          selectedSubTabIndex = 1,
          showSubTabBar = !inSubPage,
          enableBackdropSampling = true,
        ) {
          MochiButton(onClick = { inSubPage = !inSubPage }) {
            Text(if (inSubPage) "返回二级" else "进入三级")
          }
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithText("超星学习通").assertExists()
    composeRule.onNodeWithText("选座", useUnmergedTree = true).assertExists()

    // Enter Level-3 sub-page (title updates immediately, floating glass MochiTabBar animates out)
    composeRule.onNodeWithText("进入三级").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("文学借阅区").assertExists()
    Thread.sleep(450L)
    composeRule.waitForIdle()

    // Return to Level-2 (title updates synchronously, floating glass MochiTabBar animates back in)
    composeRule.onNodeWithText("返回二级").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("超星学习通").assertExists()
    Thread.sleep(450L)
    composeRule.waitForIdle()
    composeRule.onNodeWithText("选座", useUnmergedTree = true).assertExists()
  }
}
