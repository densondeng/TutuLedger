package com.friday.wimm.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.LifecycleEventEffect
import com.friday.wimm.data.repository.HomeSummary
import com.friday.wimm.ui.stats.ReportSelection
import com.friday.wimm.ui.stats.ReportSnapshot
import com.friday.wimm.ui.cards.CardDetailData
import java.time.LocalDate
import java.time.ZoneId
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import com.friday.wimm.ui.stats.MonthlyStatsScreen
import com.friday.wimm.ui.home.HomeScreen
import com.friday.wimm.ui.cards.CardsScreen
import com.friday.wimm.ui.cards.CreateCardScreen
import com.friday.wimm.ui.cards.CardDetailScreen
import com.friday.wimm.ui.cards.CategoryManageScreen
import com.friday.wimm.ui.settings.SettingsScreen
import com.friday.wimm.ui.permissions.PermissionsScreen
import com.friday.wimm.MyApplication
import com.friday.wimm.data.model.Card

sealed class Screen(val route: String, val title: String, val icon: ImageVector) {
    object Home : Screen("home", "首页", Icons.Default.Home)
    object Stats : Screen("stats", "统计", Icons.Default.DateRange)
    object Settings : Screen("settings", "设置", Icons.Default.Settings)
}

@Composable
fun AppNavigation() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("wimm_prefs", android.content.Context.MODE_PRIVATE) }
    var permissionsDone by remember { mutableStateOf(prefs.getBoolean("permissions_done", false)) }

    if (!permissionsDone) {
        PermissionsScreen(onAllGranted = {
            prefs.edit().putBoolean("permissions_done", true).apply()
            permissionsDone = true
        })
    } else {
        MainContent()
    }
}

// 日期或时区改变时重置，账本修订时保留同一查询的结果直至刷新完成。
internal class LedgerCache(val today: LocalDate, val zone: ZoneId) {
    val home = PageData<Pair<Card, List<Card>>, HomeSummary>()
    val stats = PageData<ReportSelection, ReportSnapshot>()
    val detail = PageData<Card, CardDetailData>()
}

@Composable
private fun MainContent() {
    val app = LocalContext.current.applicationContext as MyApplication
    // 同一次账本变更只读一次卡片列表，首页和卡片页使用相同版本。
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var retry by remember { mutableIntStateOf(0) }
    var failed by remember(retry) { mutableStateOf(false) }
    val ledger by produceState<Pair<Long, List<Card>>?>(null, app, lifecycle, retry) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            app.databaseHelper.changes.collectLatest { version ->
                if (value?.first == version) return@collectLatest
                val cards = try {
                    withContext(Dispatchers.IO) {
                        val existing = app.cardRepository.getAllCards()
                        if (existing.none { it.isGlobal }) {
                            app.cardRepository.insertCard(Card(name = "全局统计", startTime = System.currentTimeMillis(), isGlobal = true))
                        }
                        existing
                    }
                } catch (_: android.database.SQLException) {
                    failed = true
                    return@collectLatest
                }
                failed = false
                // 创建默认卡片会发出新版本，等下一次读取返回完整列表。
                if (cards.any { it.isGlobal }) value = version to cards
            }
        }
    }
    if (failed) {
        LoadingView("正在打开账本", Modifier.fillMaxSize()) { retry++ }
        return
    }
    val (version, cards) = ledger ?: run {
        LoadingView("正在打开账本", Modifier.fillMaxSize())
        return
    }
    var zone by remember { mutableStateOf(ZoneId.systemDefault()) }
    var today by remember { mutableStateOf(LocalDate.now(zone)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        zone = ZoneId.systemDefault()
        today = LocalDate.now(zone)
    }
    LaunchedEffect(lifecycle, zone, today) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val midnight = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            kotlinx.coroutines.delay((midnight - System.currentTimeMillis()).coerceAtLeast(1))
            zone = ZoneId.systemDefault()
            today = LocalDate.now(zone)
        }
    }
    val cache = remember(today, zone) { LedgerCache(today, zone) }
    val screens = remember { listOf(Screen.Home, Screen.Stats, Screen.Settings) }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { screens.size })
    val coroutineScope = rememberCoroutineScope()
    val tabState = rememberSaveableStateHolder()
    val visited = remember { mutableStateListOf(pagerState.currentPage) }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            if (page !in visited) visited.add(page)
        }
    }

    val prefs = remember { app.getSharedPreferences("wimm_prefs", android.content.Context.MODE_PRIVATE) }
    // 只清理已删除的卡片，允许隐藏全部卡片。
    var hiddenIds by remember(version) {
        val saved = prefs.getStringSet("hidden_home_cards", emptySet()).orEmpty()
        mutableStateOf(saved.intersect(cards.map { it.id.toString() }.toSet()))
    }
    val homeCards = remember(cards, hiddenIds) { cards.filter { it.id.toString() !in hiddenIds } }
    LaunchedEffect(version, hiddenIds) {
        if (hiddenIds != prefs.getStringSet("hidden_home_cards", emptySet())) {
            prefs.edit().putStringSet("hidden_home_cards", hiddenIds).apply()
        }
    }
    var currentSubPage by remember { mutableStateOf<String?>(null) }
    var selectedCard by remember { mutableStateOf<Card?>(null) }
    var settingsDetail by remember { mutableStateOf(false) }
    val showNavBar = currentSubPage == null && !settingsDetail

    Scaffold(
        containerColor = Color.Transparent,
        bottomBar = {
            if (showNavBar) {
                NavigationBar {
                    screens.forEachIndexed { index, screen ->
                        NavigationBarItem(
                            icon = { Icon(screen.icon, contentDescription = screen.title) },
                            label = { Text(screen.title) },
                            selected = pagerState.currentPage == index,
                            onClick = {
                                if (pagerState.currentPage != index || pagerState.isScrollInProgress) {
                                    coroutineScope.launch { pagerState.scrollToPage(index) }
                                }
                            }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        when (currentSubPage) {
            "stats_categories" -> CategoryManageScreen { currentSubPage = null }
            "cards" -> CardsScreen(
                cards = cards,
                homeCards = homeCards,
                onHomeChange = { card, show ->
                    val id = card.id.toString()
                    if (show) hiddenIds = hiddenIds - id
                    else hiddenIds = hiddenIds + id
                },
                onBack = { currentSubPage = null },
                onCardClick = { card ->
                    selectedCard = card
                    currentSubPage = "card_detail"
                },
                onCreateCard = { currentSubPage = "create_card" },
                onDeleteCard = { card ->
                    coroutineScope.launch(Dispatchers.IO) { app.cardRepository.deleteCard(card.id) }
                }
            )
            "create_card" -> CreateCardScreen(
                onBack = { currentSubPage = "cards" },
                onCreated = { currentSubPage = "cards" }
            )
            "card_detail" -> {
                selectedCard?.let { card ->
                    CardDetailScreen(
                        card = card,
                        cache = cache,
                        version = version,
                        onBack = {
                            currentSubPage = "cards"
                            selectedCard = null
                        },
                        onManageCategories = {}
                    )
                }
            }
            else -> tabState.SaveableStateProvider("tabs") {
                HorizontalPager(
                    state = pagerState,
                    // 固定标签按需创建，保留已访问页面。点击直接切换，手势仍可左右滑动。
                    beyondViewportPageCount = screens.lastIndex,
                    modifier = Modifier.padding(innerPadding),
                    userScrollEnabled = showNavBar
                ) { page ->
                    val active = pagerState.currentPage == page
                    if (!active && page !in visited && page != pagerState.targetPage) return@HorizontalPager
                    when (screens[page]) {
                        Screen.Home -> HomeScreen(homeCards, cards.first { it.isGlobal }, cache, version, active, onCards = { currentSubPage = "cards" }) {
                            coroutineScope.launch { pagerState.scrollToPage(screens.indexOf(Screen.Stats)) }
                        }
                        Screen.Stats -> MonthlyStatsScreen(cache, version, active) {
                            currentSubPage = "stats_categories"
                        }
                        Screen.Settings -> SettingsScreen(onSubPageChanged = { settingsDetail = it })
                    }
                }
            }
        }
    }
}
