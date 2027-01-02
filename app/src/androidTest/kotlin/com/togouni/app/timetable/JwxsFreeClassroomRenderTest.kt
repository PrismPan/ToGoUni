package com.togouni.app.timetable

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.LaunchedEffect
import com.togouni.app.hub.JwxsAcademicState
import com.togouni.app.hub.PersonalizationSheetContent
import com.togouni.app.hub.TguHubUiState
import com.togouni.app.hub.TguJwxsActions
import com.togouni.core.designsystem.motion.resolveTguNavPageTransition
import com.togouni.core.model.JwxsExamItem
import ui.feice.mochi.navigation.MochiNavHost
import ui.feice.mochi.navigation.rememberMochiNavigator
import com.togouni.core.designsystem.components.DynamicHealthShieldIcon
import com.togouni.core.designsystem.components.LocalTguOverlayBackdrop
import com.togouni.core.designsystem.components.LocalTguOverlayBackdropDemand
import com.togouni.core.designsystem.components.ShieldHealthState
import com.togouni.core.designsystem.components.TguDemandBackdropBox
import com.togouni.core.designsystem.components.TguMochiConfirmDialog
import com.togouni.core.designsystem.components.TguMochiFilterDropdown
import com.togouni.core.designsystem.components.TguMochiHeroStage
import com.togouni.core.designsystem.components.TguMochiIconDropdown
import com.togouni.core.designsystem.components.TguMochiLazySheet
import com.togouni.core.designsystem.components.TguMochiListCard
import com.togouni.core.designsystem.components.TguMochiListPickerRow
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiPayloadSheet
import com.togouni.core.designsystem.components.TguMochiSecondaryScaffold
import com.togouni.core.designsystem.components.TguMochiSecondaryTabHost
import com.togouni.core.designsystem.components.TguMochiSheet
import com.togouni.core.designsystem.components.TguMochiSheetHeroStage
import com.togouni.core.designsystem.components.TguMochiTabScaffold
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.components.tguMochiListSection
import com.togouni.core.designsystem.components.TguOverlayBackdropDemand
import com.togouni.core.designsystem.components.TguTopBar
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.theme.TguMochiRoot
import com.togouni.core.designsystem.theme.TguThemeMode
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
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.rememberMochiBackdrop
import ui.feice.mochi.theme.MochiDefaults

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

  @Test
  fun rootDemandBackdrop_tabPeekPayloadSheet_andDiagnosticsSheet_acquireAndReleaseWithoutCycle() {
    val tabs = persistentListOf(
      MochiTabItem(label = "今日", icon = { TguIcon(name = TguIconNames.TODAY, contentDescription = null) }),
      MochiTabItem(label = "课表", icon = { TguIcon(name = TguIconNames.TIMETABLE, contentDescription = null) }),
    )
    lateinit var shellDemand: TguOverlayBackdropDemand
    var topBarSawSolidBackdrop = false
    var tabBodySawNullBackdrop = false
    var tabBodyCompositions = 0

    composeRule.setContent {
      TguMochiRoot(performanceTier = VisualPerformanceTier.HIGH) {
        val groupedBg = MochiDefaults.groupedBackground()
        val shellBackdrop = rememberMochiBackdrop(groupedBg)
        shellDemand = remember { TguOverlayBackdropDemand() }
        var selectedTab by remember { mutableIntStateOf(0) }
        val showDiagnosticsState = remember { mutableStateOf(false) }
        val activePeekState = remember { mutableStateOf<String?>(null) }
        val peekSeqState = remember { mutableIntStateOf(0) }
        val diagPickerIdxState = remember { mutableIntStateOf(0) }
        var tabQuery by remember { mutableStateOf("") }
        var tabSortIdx by remember { mutableIntStateOf(0) }

        CompositionLocalProvider(
          LocalTguOverlayBackdrop provides shellBackdrop,
          LocalTguOverlayBackdropDemand provides shellDemand,
        ) {
          TguDemandBackdropBox(
            backdrop = shellBackdrop,
            demand = shellDemand,
            modifier = Modifier.fillMaxSize(),
          ) {
            CompositionLocalProvider(LocalMochiBackdrop provides null) {
              TguMochiTabScaffold(
                items = tabs,
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
                topBar = {
                  topBarSawSolidBackdrop = LocalMochiBackdrop.current != null
                  TguTopBar(
                    title = "今日",
                    trailingActions = {
                      DynamicHealthShieldIcon(
                        state = ShieldHealthState.OK,
                        onClick = { showDiagnosticsState.value = true },
                      )
                    },
                  )
                },
              ) {
                tabBodySawNullBackdrop = LocalMochiBackdrop.current == null
                tabBodyCompositions += 1
                Column(
                  modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                  verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                  MochiSearchBar(
                    query = tabQuery,
                    onQueryChange = { tabQuery = it },
                    placeholder = "主页搜索",
                    modifier = Modifier.fillMaxWidth(),
                  )
                  TguMochiFilterDropdown(
                    options = persistentListOf("全部服务", "仅在线"),
                    selectedIndex = tabSortIdx,
                    onSelect = { tabSortIdx = it },
                    modifier = Modifier.fillMaxWidth(),
                  )
                  MochiButton(
                    onClick = {
                      peekSeqState.intValue += 1
                      activePeekState.value = "校园一卡通"
                    },
                  ) {
                    Text("打开主页小组件")
                  }
                }

                TestTabPeekHost(
                  activePeekState = activePeekState,
                  peekSeqState = peekSeqState,
                )
              }
            }
          }

          TestRootDiagnosticsHost(
            showDiagnosticsState = showDiagnosticsState,
            diagPickerIdxState = diagPickerIdxState,
          )
        }
      }
    }

    composeRule.waitForIdle()
    assertTrue("TguTopBar must receive solid glass backdrop in HIGH tier", topBarSawSolidBackdrop)
    assertTrue("Tab body must keep LocalMochiBackdrop == null to prevent RenderNode cycles", tabBodySawNullBackdrop)
    assertTrue("Shell backdrop demand must stay idle before any root sheet opens", !shellDemand.hasReaders)

    // 1. Exercise in-tab MochiSearchBar + TguMochiFilterDropdown under demand-driven tab backdrop
    composeRule.onNode(hasSetTextAction()).performClick()
    composeRule.waitForIdle()
    composeRule.onNode(hasSetTextAction()).performTextInput("一卡通")
    composeRule.waitForIdle()
    composeRule.onNodeWithText("全部服务").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("仅在线").performClick()
    Thread.sleep(450L)
    composeRule.waitForIdle()
    assertTrue("In-tab dropdown must NOT trigger root shell backdrop capture", !shellDemand.hasReaders)

    // 2. Open, dismiss, and re-open in-tab TguMochiPayloadSheet (simulating repeated Home widget
    //    taps): must keep shellDemand idle AND cause 0 recompositions of the tab body.
    val compositionsBeforePeek = tabBodyCompositions
    repeat(2) {
      composeRule.onNodeWithText("打开主页小组件").performClick()
      composeRule.waitUntil(timeoutMillis = 3_000L) {
        runCatching { composeRule.onNodeWithText("速览内容：校园一卡通").assertExists(); true }.getOrDefault(false)
      }
      assertTrue("In-tab peek sheet must NOT trigger root shell backdrop capture", !shellDemand.hasReaders)
      composeRule.onNodeWithContentDescription("关闭").performClick()
      Thread.sleep(500L)
      composeRule.waitForIdle()
    }
    assertEquals(
      "Opening/closing in-tab peek sheet must NOT recompose the tab body",
      compositionsBeforePeek,
      tabBodyCompositions,
    )

    // 3. Open root-level Diagnostics sheet (acquires shellDemand without recomposing tab body),
    //    open inner MochiPageMenuHost lazy Liquid Glass picker, dismiss, and verify release.
    val compositionsBeforeDiagnostics = tabBodyCompositions
    composeRule.onNodeWithContentDescription("服务状态：正常").performClick()
    composeRule.waitUntil(timeoutMillis = 3_000L) {
      runCatching { composeRule.onNodeWithText("服务连接状态").assertExists(); true }.getOrDefault(false)
    }
    assertTrue("Root Diagnostics sheet must acquire shell backdrop demand", shellDemand.hasReaders)
    assertEquals(
      "Opening root Diagnostics sheet must NOT recompose the active tab body",
      compositionsBeforeDiagnostics,
      tabBodyCompositions,
    )
    composeRule.onNodeWithText("自动检测").performClick()
    composeRule.waitUntil(timeoutMillis = 3_000L) {
      runCatching { composeRule.onNodeWithText("仅手动").assertExists(); true }.getOrDefault(false)
    }
    composeRule.onNodeWithText("仅手动").performClick()
    Thread.sleep(450L)
    composeRule.waitForIdle()
    composeRule.onNodeWithContentDescription("关闭").performClick()
    composeRule.waitUntil(timeoutMillis = 3_000L) {
      !shellDemand.hasReaders
    }
    assertTrue("Shell backdrop demand must release cleanly after sheet exit spring", !shellDemand.hasReaders)
  }

  @Test
  fun adaptiveTypography_longHeroTitleAndMarqueeListRows_renderCleanlyUnderHighTier() {
    composeRule.setContent {
      TguMochiRoot(performanceTier = VisualPerformanceTier.HIGH) {
        TguMochiSheet(
          visible = true,
          title = "学习通考务详情",
          onDismiss = {},
        ) {
          TguMochiHeroStage(
            eyebrow = "第 17 周 · 周日",
            headline = "周一 08:20",
            subtitle = "高等数学C(理三1)",
            modifier = Modifier.testTag("numeric_hero_stage"),
          )
          TguMochiSheetHeroStage(
            eyebrow = "课程通知",
            headline = "《大学生健康教育（2026秋）》",
            subtitle = "期末集中考试 · 剩 15 天",
          )
          TguMochiListCard {
            TguMochiListRow(
              title = "考试时间",
              value = "20周 2027-01-11 星期一 08:30-10:30",
            )
            TguMochiListRow(
              title = "考场地点",
              value = "东区 第二公共教学楼 A217",
            )
            TguMochiListRow(
              title = "座位号",
              value = "暂未分配",
            )
          }
        }
      }
    }

    composeRule.waitForIdle()
    val heroBounds = composeRule.onNodeWithTag("numeric_hero_stage").fetchSemanticsNode().boundsInRoot
    val headlineBounds = composeRule.onNodeWithText("周一 08:20", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    val heroCenterX = (heroBounds.left + heroBounds.right) / 2f
    val headlineCenterX = (headlineBounds.left + headlineBounds.right) / 2f
    assertTrue(
      "Numeric Hero headline must stay horizontally centered (heroCenter=$heroCenterX, headlineCenter=$headlineCenterX)",
      abs(heroCenterX - headlineCenterX) <= 4f,
    )
    composeRule.onNodeWithText("《大学生健康教育（2026秋）》").assertExists()
    composeRule.onNodeWithText("20周 2027-01-11 星期一 08:30-10:30", useUnmergedTree = true).assertExists()
    composeRule.onNodeWithText("东区 第二公共教学楼 A217", useUnmergedTree = true).assertExists()
    composeRule.onNodeWithText("暂未分配", useUnmergedTree = true).assertExists()
  }

  @Test
  fun coldStart_openJwxsAndTapExam_rendersExamDetailSheetContent() {
    val exam = JwxsExamItem(
      id = "exam_math_1",
      courseName = "高等数学C(理三1)",
      examName = "期末集中考试",
      timeText = "20周 2027-01-11 星期一 10:30-12:10",
      place = "东区 第二公共教学楼 A217",
      seat = "",
      startEpochMs = System.currentTimeMillis() + 15L * 86_400_000L,
      courseCode = "10811156-02",
      examNotice = "",
      admissionTicket = "",
    )
    val openJwxs = mutableStateOf(false)
    composeRule.setContent {
      TguMochiRoot(performanceTier = VisualPerformanceTier.HIGH) {
        val nav = rememberMochiNavigator("root")
        val groupedBg = MochiDefaults.groupedBackground()
        val shellBackdrop = rememberMochiBackdrop(groupedBg)
        val shellDemand = remember { TguOverlayBackdropDemand() }
        val state = TguHubUiState(
          currentWeek = 17,
          totalWeeks = 19,
          termCode = "2026-2027-1-1",
          savedJwxsExams = listOf(exam),
          visualPerformanceTier = VisualPerformanceTier.HIGH,
        )
        LaunchedEffect(openJwxs.value) {
          if (openJwxs.value && nav.current != "service/jwxs") {
            nav.push("service/jwxs")
          }
        }
        CompositionLocalProvider(
          LocalTguOverlayBackdrop provides shellBackdrop,
          LocalTguOverlayBackdropDemand provides shellDemand,
        ) {
          TguDemandBackdropBox(
            backdrop = shellBackdrop,
            demand = shellDemand,
            modifier = Modifier.fillMaxSize(),
          ) {
            CompositionLocalProvider(LocalMochiBackdrop provides null) {
              MochiNavHost(
                navigator = nav,
                defaultTransition = resolveTguNavPageTransition(VisualPerformanceTier.HIGH, false),
                windowGlass = false,
                modifier = Modifier.fillMaxSize(),
              ) { route ->
                if (route == "service/jwxs") {
                  var selectedSection by remember { mutableIntStateOf(0) }
                  val subTabs = remember {
                    persistentListOf(
                      MochiTabItem(label = "概览") { tint -> TguIcon(TguIconNames.CAMPUS, null, tint = tint) },
                      MochiTabItem(label = "成绩") { tint -> TguIcon(TguIconNames.TREND, null, tint = tint) },
                      MochiTabItem(label = "方案") { tint -> TguIcon(TguIconNames.JWXS, null, tint = tint) },
                      MochiTabItem(label = "教室") { tint -> TguIcon(TguIconNames.FREE_CLASSROOM, null, tint = tint) },
                    )
                  }
                  TguMochiSecondaryScaffold(
                    title = "教务系统",
                    subtitle = state.termCode,
                    onNavigateBack = { nav.pop() },
                    subTabs = subTabs,
                    selectedSubTabIndex = selectedSection,
                    onSelectSubTab = { selectedSection = it },
                  ) { bottomClearance ->
                    JwxsSecondaryContent(
                      state = state,
                      selectedSection = selectedSection,
                      bottomContentPadding = bottomClearance,
                      jwxsActions = TguJwxsActions(
                        onToggleJwxsKeepAlive = {},
                        onSelectJwxsSection = { selectedSection = it },
                        onSubmitJwxsCookieLogin = {},
                        onTriggerJwxsSync = {},
                        onRefreshJwxsCaptcha = {},
                        onSubmitJwxsLogin = { _, _, _ -> },
                        onDismissJwxsLogin = {},
                      ),
                      onJumpToTimetable = {},
                    )
                  }
                } else {
                  Column(modifier = Modifier.fillMaxSize()) {
                    MochiButton(onClick = { openJwxs.value = true }) { Text("打开教务系统") }
                  }
                }
              }
            }
          }
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithText("打开教务系统").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000L) {
      runCatching { composeRule.onNodeWithText("高等数学C(理三1)").assertExists(); true }.getOrDefault(false)
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithText("高等数学C(理三1)").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000L) {
      runCatching {
        composeRule.onNodeWithContentDescription("关闭").fetchSemanticsNode().boundsInRoot.height > 20f
      }.getOrDefault(false)
    }
    Thread.sleep(500L)
    composeRule.waitForIdle()

    val closeBounds = composeRule.onNodeWithContentDescription("关闭").fetchSemanticsNode().boundsInRoot
    val titleBounds = composeRule.onNodeWithText("教务考务详情").fetchSemanticsNode().boundsInRoot
    val timeLabelBounds = composeRule.onNodeWithText("考试时间", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    val placeLabelBounds = composeRule.onNodeWithText("考场地点", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    assertTrue("Cold-start sheet close button must render with visible bounds: $closeBounds", closeBounds.width > 40f && closeBounds.height > 40f)
    assertTrue("Cold-start sheet header title must render with visible bounds: $titleBounds", titleBounds.width > 60f && titleBounds.height > 20f)
    assertTrue("Cold-start sheet body row must render with visible bounds: $timeLabelBounds", timeLabelBounds.width > 60f && timeLabelBounds.height > 20f)
    assertTrue(
      "Marquee trailing value must NOT encroach on left '考试时间' label (timeLabel=$timeLabelBounds, placeLabel=$placeLabelBounds)",
      abs(timeLabelBounds.width - placeLabelBounds.width) <= 12f,
    )

    // Dismiss sheet cleanly and verify re-open also stays crisp
    composeRule.onNodeWithContentDescription("关闭").performClick()
    Thread.sleep(500L)
    composeRule.waitForIdle()
    composeRule.onNodeWithText("高等数学C(理三1)").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000L) {
      runCatching {
        composeRule.onNodeWithText("教务考务详情").fetchSemanticsNode().boundsInRoot.height > 20f
      }.getOrDefault(false)
    }
    val reopenCloseBounds = composeRule.onNodeWithContentDescription("关闭").fetchSemanticsNode().boundsInRoot
    assertTrue("Reopened sheet close button must remain visible: $reopenCloseBounds", reopenCloseBounds.height > 40f)
  }

  /**
   * Regression for bottom-sheet header-body overlap in Mochi 0.8.1: verifies that cold-start
   * [TguMochiSheet] ("服务连接状态") and [TguMochiPayloadSheet] ("学业与绩点") render their
   * leading [TguMochiSheetHeroStage] strictly below both the close button and header title,
   * and remain cleanly separated after dismiss + reopen without white flashes.
   */
  @Test
  fun coldStart_rootSheets_heroStageClearsHeaderWithoutOverlap() {
    var openDiagnostics: (() -> Unit)? = null
    var openGpaPeek: (() -> Unit)? = null

    composeRule.setContent {
      TguMochiRoot(
        themeMode = TguThemeMode.LIGHT,
        performanceTier = VisualPerformanceTier.HIGH,
      ) {
        val groupedBg = MochiDefaults.groupedBackground()
        val overlayBackdrop = rememberMochiBackdrop(groupedBg)
        val overlayDemand = remember { TguOverlayBackdropDemand() }
        val showDiagnostics = remember { mutableStateOf(false) }
        val activePeek = remember { mutableStateOf<String?>(null) }
        val peekSeq = remember { mutableIntStateOf(0) }
        openDiagnostics = { showDiagnostics.value = true }
        openGpaPeek = {
          peekSeq.intValue += 1
          activePeek.value = "学业与绩点"
        }

        CompositionLocalProvider(
          LocalTguOverlayBackdrop provides overlayBackdrop,
          LocalTguOverlayBackdropDemand provides overlayDemand,
        ) {
          Box(modifier = Modifier.fillMaxSize()) {
            TguDemandBackdropBox(
              backdrop = overlayBackdrop,
              demand = overlayDemand,
              modifier = Modifier.fillMaxSize(),
            ) {
              Column(modifier = Modifier.fillMaxSize()) {
                Text("校园服务首页")
              }
            }

            TguMochiSheet(
              visible = showDiagnostics.value,
              title = "服务连接状态",
              onDismiss = { showDiagnostics.value = false },
            ) {
              TguMochiSheetHeroStage(
                eyebrow = "连接正常",
                eyebrowTone = TguMochiTone.SUCCESS,
                headline = "5 / 5 已连接",
                subtitle = "已连接的校园服务均运行正常",
              )
              TguMochiListCard {
                TguMochiListRow(title = "天工大教务 (jwxs)", value = "正常")
              }
            }

            TguMochiPayloadSheet(
              value = activePeek.value,
              requestKey = peekSeq.intValue,
              title = { it },
              onDismiss = { activePeek.value = null },
            ) {
              TguMochiSheetHeroStage(
                eyebrow = "4分制平均学分绩点",
                eyebrowTone = TguMochiTone.PRIMARY,
                headline = "3.79",
                subtitle = "已通过 0 / 3 门课程",
              )
              TguMochiListCard {
                TguMochiListRow(title = "高等数学C(理三1)", value = "未出分")
              }
            }
          }
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.runOnIdle { openDiagnostics?.invoke() }
    composeRule.waitUntil(timeoutMillis = 5_000L) {
      runCatching {
        composeRule.onNodeWithText("5 / 5 已连接", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.height > 10f
      }.getOrDefault(false)
    }
    Thread.sleep(450L)
    composeRule.waitForIdle()

    val diagClose = composeRule.onNodeWithContentDescription("关闭").fetchSemanticsNode().boundsInRoot
    val diagTitle = composeRule.onNodeWithText("服务连接状态").fetchSemanticsNode().boundsInRoot
    val diagEyebrow = composeRule.onNodeWithText("连接正常", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    val diagHeadline = composeRule.onNodeWithText("5 / 5 已连接", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    val diagHeaderBottom = maxOf(diagClose.bottom, diagTitle.bottom)
    assertTrue(
      "Diagnostics hero eyebrow ($diagEyebrow) must start below header bottom ($diagHeaderBottom; close=$diagClose, title=$diagTitle)",
      diagEyebrow.top >= diagHeaderBottom - 2f,
    )
    assertTrue(
      "Diagnostics hero headline ($diagHeadline) must sit cleanly below header bottom ($diagHeaderBottom)",
      diagHeadline.top > diagHeaderBottom,
    )

    // Dismiss and open payload sheet ("学业与绩点")
    composeRule.onNodeWithContentDescription("关闭").performClick()
    Thread.sleep(500L)
    composeRule.waitForIdle()

    composeRule.runOnIdle { openGpaPeek?.invoke() }
    composeRule.waitUntil(timeoutMillis = 5_000L) {
      runCatching {
        composeRule.onNodeWithText("3.79", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.height > 10f
      }.getOrDefault(false)
    }
    Thread.sleep(450L)
    composeRule.waitForIdle()

    val gpaClose = composeRule.onNodeWithContentDescription("关闭").fetchSemanticsNode().boundsInRoot
    val gpaTitle = composeRule.onNodeWithText("学业与绩点").fetchSemanticsNode().boundsInRoot
    val gpaEyebrow = composeRule.onNodeWithText("4分制平均学分绩点", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    val gpaHeadline = composeRule.onNodeWithText("3.79", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    val gpaHeaderBottom = maxOf(gpaClose.bottom, gpaTitle.bottom)
    assertTrue(
      "GPA peek hero eyebrow ($gpaEyebrow) must start below header bottom ($gpaHeaderBottom; close=$gpaClose, title=$gpaTitle)",
      gpaEyebrow.top >= gpaHeaderBottom - 2f,
    )
    assertTrue(
      "GPA peek hero headline ($gpaHeadline) must sit cleanly below header bottom ($gpaHeaderBottom)",
      gpaHeadline.top > gpaHeaderBottom,
    )
  }

  /**
   * Regression for always-mounted [TguMochiLazySheet] used by Ujing store pickers: verifies
   * header clearance, full-height lazy store rendering without bottom blank truncation, and
   * smooth dismiss + reopen lifecycle with zero blank collapse.
   */
  @Test
  fun coldStart_tguMochiLazySheet_clearsHeaderAndReopensSmoothly() {
    var openPicker: (() -> Unit)? = null
    val sampleStores = (1..14).map { idx -> "示例宿舍${idx}号楼-1楼" }

    composeRule.setContent {
      TguMochiRoot(
        themeMode = TguThemeMode.LIGHT,
        performanceTier = VisualPerformanceTier.HIGH,
      ) {
        val groupedBg = MochiDefaults.groupedBackground()
        val overlayBackdrop = rememberMochiBackdrop(groupedBg)
        val overlayDemand = remember { TguOverlayBackdropDemand() }
        val pickerOpen = remember { mutableStateOf(false) }
        var keyword by remember { mutableStateOf("") }
        openPicker = { pickerOpen.value = true }

        CompositionLocalProvider(
          LocalTguOverlayBackdrop provides overlayBackdrop,
          LocalTguOverlayBackdropDemand provides overlayDemand,
        ) {
          Box(modifier = Modifier.fillMaxSize()) {
            TguDemandBackdropBox(
              backdrop = overlayBackdrop,
              demand = overlayDemand,
              modifier = Modifier.fillMaxSize(),
            ) {
              Column(modifier = Modifier.fillMaxSize()) {
                Text("洗衣房宿主页")
              }
            }

            TguMochiLazySheet(
              visible = pickerOpen.value,
              title = "选择常用洗衣房",
              onDismiss = { pickerOpen.value = false },
              detents = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
              initialDetent = MochiSheetDetent.Large,
            ) {
              item(key = "search_bar") {
                MochiSearchBar(
                  query = keyword,
                  onQueryChange = { keyword = it },
                  placeholder = "搜楼栋",
                  modifier = Modifier.fillMaxWidth(),
                )
              }
              tguMochiListSection(key = "store_list") {
                sampleStores.forEach { name ->
                  row(key = name) {
                    TguMochiListRow(
                      title = name,
                      subtitle = "示例主体 · 空 2/4",
                      value = "空 2/4",
                      onClick = { pickerOpen.value = false },
                    )
                  }
                }
              }
            }
          }
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.runOnIdle { openPicker?.invoke() }
    composeRule.waitUntil(timeoutMillis = 5_000L) {
      runCatching {
        composeRule.onNodeWithText("示例宿舍1号楼-1楼", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.height > 10f
      }.getOrDefault(false)
    }
    Thread.sleep(450L)
    composeRule.waitForIdle()

    val closeBounds = composeRule.onNodeWithContentDescription("关闭").fetchSemanticsNode().boundsInRoot
    val titleBounds = composeRule.onNodeWithText("选择常用洗衣房").fetchSemanticsNode().boundsInRoot
    val firstRowBounds = composeRule.onNodeWithText("示例宿舍1号楼-1楼", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    val headerBottom = maxOf(closeBounds.bottom, titleBounds.bottom)
    assertTrue(
      "LazySheet first store row ($firstRowBounds) must start strictly below header ($headerBottom)",
      firstRowBounds.top > headerBottom,
    )

    // Smooth dismiss via close button and clean reopen
    composeRule.onNodeWithContentDescription("关闭").performClick()
    Thread.sleep(500L)
    composeRule.waitForIdle()

    composeRule.runOnIdle { openPicker?.invoke() }
    composeRule.waitUntil(timeoutMillis = 5_000L) {
      runCatching {
        composeRule.onNodeWithText("示例宿舍1号楼-1楼", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.height > 10f
      }.getOrDefault(false)
    }
    val reopenedClose = composeRule.onNodeWithContentDescription("关闭").fetchSemanticsNode().boundsInRoot
    assertTrue("Reopened LazySheet close button must remain visible: $reopenedClose", reopenedClose.height > 40f)
  }

  /**
   * Regression guard for cross-Tag switching (`0 -> 3 -> 1 -> 4 -> 0`) inside
   * [TguMochiSecondaryScaffold] + [TguMochiSecondaryTabHost] powered by Mochi 0.8.5 native
   * `MochiTabPageTransition` + `LocalTabBarLink` under HIGH Liquid Glass.
   */
  @Test
  fun tguMochiSecondaryTabHost_crossTagJumps_transitionCleanlyUnderHighGlass() {
    var selectTabFn: ((Int) -> Unit)? = null
    composeRule.setContent {
      TguMochiRoot(
        performanceTier = VisualPerformanceTier.HIGH,
        systemBarAppearance = false,
      ) {
        var selectedIdx by remember { mutableIntStateOf(0) }
        selectTabFn = { selectedIdx = it }
        val subTabs = remember {
          persistentListOf(
            MochiTabItem(label = "洗烘") { tint -> TguIcon(TguIconNames.UJING_WASHER, null, tint = tint) },
            MochiTabItem(label = "饮水") { tint -> TguIcon(TguIconNames.UJING_WATER, null, tint = tint) },
            MochiTabItem(label = "洗浴") { tint -> TguIcon(TguIconNames.UJING_SHOWER, null, tint = tint) },
            MochiTabItem(label = "吹风") { tint -> TguIcon(TguIconNames.UJING_DRYER, null, tint = tint) },
            MochiTabItem(label = "统计") { tint -> TguIcon(TguIconNames.STATS, null, tint = tint) },
          )
        }
        TguMochiSecondaryScaffold(
          title = "U 净校园生活",
          subtitle = "跨 Tag 回归",
          onNavigateBack = {},
          subTabs = subTabs,
          selectedSubTabIndex = selectedIdx,
          onSelectSubTab = { selectedIdx = it },
        ) {
          TguMochiSecondaryTabHost(
            selectedIndex = selectedIdx,
            pageCount = subTabs.size,
            onSelectPage = { selectedIdx = it },
            modifier = Modifier.fillMaxSize(),
          ) { page ->
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
              Text("二级页内容 #$page")
            }
          }
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithText("二级页内容 #0").fetchSemanticsNode()

    // Non-adjacent cross-Tag jumps: 0 -> 3 -> 1 -> 4 -> 0
    listOf(3, 1, 4, 0).forEach { target ->
      composeRule.runOnIdle { selectTabFn?.invoke(target) }
      composeRule.waitUntil(timeoutMillis = 5_000L) {
        runCatching {
          composeRule.onNodeWithText("二级页内容 #$target").fetchSemanticsNode().boundsInRoot.height > 10f
        }.getOrDefault(false)
      }
      Thread.sleep(160L)
      composeRule.waitForIdle()
    }
  }

  /**
   * Regression for intrinsics queries (`ButtonRowMeasurePolicy.measure` / `IntrinsicSize`) hitting
   * [TguMochiAnimatedText] inside [PersonalizationSheetContent] (`TguMochiListPickerRow` +
   * `TguMochiStatusChip`) under Mochi 0.8.8.
   */
  @Test
  fun personalizationSheet_withPickerRowsAndStatusChip_opensAndRendersWithoutIntrinsicCrash() {
    var openSheetFn: (() -> Unit)? = null
    composeRule.setContent {
      TguMochiRoot(
        themeMode = TguThemeMode.LIGHT,
        performanceTier = VisualPerformanceTier.HIGH,
      ) {
        var visible by remember { mutableStateOf(false) }
        openSheetFn = { visible = true }
        val backdrop = rememberMochiBackdrop(MochiDefaults.groupedBackground())
        val demand = remember { TguOverlayBackdropDemand() }
        CompositionLocalProvider(
          LocalTguOverlayBackdrop provides backdrop,
          LocalTguOverlayBackdropDemand provides demand,
        ) {
          Box(modifier = Modifier.fillMaxSize()) {
            TguDemandBackdropBox(
              backdrop = backdrop,
              demand = demand,
              modifier = Modifier.fillMaxSize(),
            ) {
              Text("设置主页")
            }
            TguMochiSheet(
              visible = visible,
              title = "外观与性能",
              onDismiss = { visible = false },
              detents = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
              initialDetent = MochiSheetDetent.Large,
            ) {
              PersonalizationSheetContent(
                state = TguHubUiState(),
                currentColumns = 2,
                onSelectTheme = {},
                onTogglePureBlackDark = {},
                onSelectFontFamily = {},
                onSelectLayoutMode = {},
                onSelectPerformanceTier = {},
              )
            }
          }
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.runOnIdle { openSheetFn?.invoke() }
    composeRule.waitUntil(timeoutMillis = 5_000L) {
      runCatching {
        composeRule.onNodeWithText("应用字体").fetchSemanticsNode().boundsInRoot.height > 10f
      }.getOrDefault(false)
    }
    composeRule.onNodeWithText("Google Sans").fetchSemanticsNode()
    composeRule.onNodeWithText("内容排布").fetchSemanticsNode()
  }
}

@androidx.compose.runtime.Composable
private fun TestTabPeekHost(
  activePeekState: androidx.compose.runtime.MutableState<String?>,
  peekSeqState: androidx.compose.runtime.MutableIntState,
) {
  TguMochiPayloadSheet(
    value = activePeekState.value,
    requestKey = peekSeqState.intValue,
    title = { it },
    onDismiss = { activePeekState.value = null },
  ) { payload ->
    Text("速览内容：$payload")
  }
}

@androidx.compose.runtime.Composable
private fun TestRootDiagnosticsHost(
  showDiagnosticsState: androidx.compose.runtime.MutableState<Boolean>,
  diagPickerIdxState: androidx.compose.runtime.MutableIntState,
) {
  TguMochiSheet(
    visible = showDiagnosticsState.value,
    title = "服务连接状态",
    onDismiss = { showDiagnosticsState.value = false },
  ) {
    TguMochiListCard {
      TguMochiListPickerRow(
        title = "检测策略",
        options = persistentListOf("自动检测", "仅手动"),
        selectedIndex = diagPickerIdxState.intValue,
        onSelect = { diagPickerIdxState.intValue = it },
      )
    }
  }
}
