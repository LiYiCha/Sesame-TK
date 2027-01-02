package fansirsqi.xposed.sesame.ui.extension

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import fansirsqi.xposed.sesame.task.otherTask2.SeckillScheduler
import fansirsqi.xposed.sesame.ui.components.FastScrollbar
import fansirsqi.xposed.sesame.util.Files
import fansirsqi.xposed.sesame.util.TimeUtil
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Date

// 会员商品分类 Tab
private val MEMBER_CATEGORIES = listOf(
    "日常抢兑" to "94000SR2025120515775004",
    "万分好物" to "94000SR2025120515776001",
    "联名周边" to "94000SR2025120515776002",
    "全部商品" to "94000SR2023102305988003"
)

private const val ALL_GOODS_DELIVERY_ID = "94000SR2023102305988003"
private const val SECKILL_MODE_RPC = "RPC"

// "全部商品"积分区间子 Tab
private val MEMBER_ZONE_NAMES = listOf("0-501分", "501-3000分", "3001-10000分", "10000分+")

/**
 * 适配深浅色模式的紧凑描边输入框
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompactOutlinedField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String? = null,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Number
) {
    val interactionSource = remember { MutableInteractionSource() }
    val textColor = MaterialTheme.colorScheme.onSurface
    val colors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = textColor,
        unfocusedTextColor = textColor,
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
        focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
        unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
        cursorColor = MaterialTheme.colorScheme.primary
    )
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = LocalTextStyle.current.copy(
            fontSize = 13.sp,
            color = textColor,
            fontFeatureSettings = "tnum"
        ),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = modifier,
        decorationBox = { innerTextField ->
            OutlinedTextFieldDefaults.DecorationBox(
                value = value,
                innerTextField = innerTextField,
                enabled = true,
                singleLine = true,
                visualTransformation = VisualTransformation.None,
                interactionSource = interactionSource,
                colors = colors,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                placeholder = if (hint != null) {
                    { Text(hint, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                } else null
            )
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeckillScreen(
    goodsList: List<MemberGood>,
    isRefreshing: Boolean,
    currentPage: Int,
    onPageChange: (Int) -> Unit,
    itemId: String,
    onItemIdChange: (String) -> Unit,
    verifyPoint: String,
    onVerifyPointChange: (String) -> Unit,
    skuId: String,
    onSkuIdChange: (String) -> Unit,
    quantityNumber: String,
    onQuantityNumberChange: (String) -> Unit,
    activeBenefitId: String,
    onActiveBenefitIdChange: (String) -> Unit,
    selectedSkuIds: List<String>,
    onSelectedSkuIdsChange: (List<String>) -> Unit,
    showScheduleDialog: Boolean,
    onShowScheduleDialogChange: (Boolean) -> Unit,
    scheduleItemId: String,
    onScheduleItemIdChange: (String) -> Unit,
    scheduleSkuId: String,
    onScheduleSkuIdChange: (String) -> Unit,
    schedulePoints: String,
    onSchedulePointsChange: (String) -> Unit,
    scheduleName: String,
    onScheduleNameChange: (String) -> Unit,
    scheduleTimeStr: String,
    onScheduleTimeStrChange: (String) -> Unit,
    scheduleType: String,
    onScheduleTypeChange: (String) -> Unit,
    onRefresh: (deliveryId: String, page: Int) -> Unit,
    onTabSelected: (deliveryId: String) -> Unit,
    currentZone: Int,
    onZoneSelected: (zone: Int) -> Unit,
    allCachedGoods: List<MemberGood>,
    isSearchMode: Boolean,
    onSearchQueryChange: (String) -> Unit,
    onServerSearch: (query: String) -> Unit,
    onBack: () -> Unit,
    onDirectJump: (good: MemberGood, quantity: Int) -> Unit
) {
    val categories = MEMBER_CATEGORIES

    // 顶层页面 Tab：0 = 商品列表，1 = 排期管理
    var mainTabIndex by rememberSaveable { mutableIntStateOf(0) }
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    var generatedUrl by remember { mutableStateOf("") }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showSearchBar by rememberSaveable { mutableStateOf(false) }
    var paramsExpanded by rememberSaveable { mutableStateOf(false) }
    var selectedExchangeStart by remember { mutableStateOf(0L) }
    var pendingDeleteTask by remember { mutableStateOf<JSONObject?>(null) }

    val goodsListState = rememberLazyListState()
    val tasksListState = rememberLazyListState()

    val scheduleTimePrefill: (Long) -> Unit = { startMillis ->
        val sdf = TimeUtil.DATE_TIME_FORMAT_THREAD_LOCAL.get()!!
        if (startMillis > System.currentTimeMillis()) {
            onScheduleTimeStrChange(sdf.format(Date(startMillis)))
        } else {
            val cal = Calendar.getInstance()
            cal.add(Calendar.HOUR_OF_DAY, 1)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            onScheduleTimeStrChange(sdf.format(cal.time))
        }
    }

    var seckillTasks by remember { mutableStateOf(listOf<JSONObject>()) }

    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current

    val loadTasks = {
        val list = mutableListOf<JSONObject>()
        try {
            val file = SeckillScheduler.getSeckillTasksFile()
            if (file.exists()) {
                val content = Files.readFromFile(file)
                if (!content.isNullOrEmpty()) {
                    val ja = JSONArray(content)
                    for (i in 0 until ja.length()) {
                        val jo = ja.optJSONObject(i)
                        if (jo != null) list.add(jo)
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        seckillTasks = list
    }

    val saveTasks = { newTasks: List<JSONObject> ->
        try {
            val file = SeckillScheduler.getSeckillTasksFile()
            val ja = JSONArray()
            newTasks.forEach { ja.put(it) }
            Files.write2File(ja.toString(), file)
            seckillTasks = newTasks
            context.sendBroadcast(Intent("com.eg.android.AlipayGphone.sesame.memberOperation").apply {
                putExtra("operation", "SYNC_SECKILL_TASKS")
            })
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    LaunchedEffect(Unit) {
        loadTasks()
    }

    LaunchedEffect(selectedTabIndex) {
        onPageChange(1)
        onTabSelected(categories[selectedTabIndex].second)
    }

    LaunchedEffect(itemId, verifyPoint, skuId, quantityNumber) {
        if (itemId.isNotEmpty() && verifyPoint.isNotEmpty()) {
            val numVal = quantityNumber.toIntOrNull() ?: 1
            val orderItemsJson = "[{\"itemId\":\"$itemId\",\"skuId\":\"$skuId\",\"number\":$numVal}]"
            val encodedOrderItems = Uri.encode(orderItemsJson)
            val extJson = "{\"requestSourceInfo\":\"来源\"}"
            val encodedExtJson = Uri.encode(extJson)
            val tmallUrl = "https://pages.tmall.com/wow/wt/act/lm-pages?env=&extJson=$encodedExtJson&orderItems=$encodedOrderItems&verifyPoint=$verifyPoint&wh_page=buy"
            generatedUrl = "https://pages.tmall.com/wow/z/wt/act/alipay-login?goToUrl=${Uri.encode(tmallUrl)}"
        } else {
            generatedUrl = ""
        }
    }

    val filteredGoods = remember(goodsList, allCachedGoods, searchQuery, isSearchMode) {
        if (searchQuery.isEmpty()) {
            goodsList
        } else {
            val scope = if (isSearchMode) goodsList else allCachedGoods
            scope.filter { it.name.contains(searchQuery, ignoreCase = true) || it.itemId.contains(searchQuery) }
        }
    }

    val paramsChevronRotation by animateFloatAsState(
        targetValue = if (paramsExpanded) 0f else -90f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
        label = "params_chevron"
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "会员商品",
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    if (mainTabIndex == 0) {
                        IconButton(onClick = {
                            if (showSearchBar && searchQuery.isNotEmpty()) {
                                searchQuery = ""
                                onSearchQueryChange("")
                            }
                            showSearchBar = !showSearchBar
                        }) {
                            Icon(
                                imageVector = if (showSearchBar) Icons.Rounded.Close else Icons.Rounded.Search,
                                contentDescription = if (showSearchBar) "关闭搜索" else "搜索商品"
                            )
                        }
                        IconButton(
                            onClick = { onRefresh(categories[selectedTabIndex].second, currentPage) },
                            enabled = !isRefreshing
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "同步商品")
                        }
                    } else {
                        IconButton(onClick = { loadTasks() }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "刷新排期")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .navigationBarsPadding()
                .imePadding()
        ) {
            // 顶部主导航：商品列表 / 排期管理
            PrimaryTabRow(selectedTabIndex = mainTabIndex) {
                Tab(
                    selected = mainTabIndex == 0,
                    onClick = { mainTabIndex = 0 },
                    text = { Text("商品列表", maxLines = 1) }
                )
                Tab(
                    selected = mainTabIndex == 1,
                    onClick = {
                        loadTasks()
                        mainTabIndex = 1
                    },
                    text = {
                        val label = if (seckillTasks.isNotEmpty()) "排期管理 (${seckillTasks.size})" else "排期管理"
                        Text(
                            text = label,
                            maxLines = 1,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                        )
                    }
                )
            }

            if (mainTabIndex == 0) {
                // 可展开搜索栏（由右上角搜索图标控制）
                AnimatedVisibility(
                    visible = showSearchBar,
                    enter = expandVertically(spring(dampingRatio = 0.85f, stiffness = 420f)) + fadeIn(tween(150)),
                    exit = shrinkVertically(spring(dampingRatio = 0.85f, stiffness = 420f)) + fadeOut(tween(120))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = {
                                searchQuery = it
                                onSearchQueryChange(it)
                            },
                            placeholder = { Text("搜索商品名或 ID", maxLines = 1) },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = {
                                        searchQuery = ""
                                        onSearchQueryChange("")
                                    }) {
                                        Icon(Icons.Rounded.Close, contentDescription = "清空")
                                    }
                                }
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { onServerSearch(searchQuery) }),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = { onServerSearch(searchQuery) },
                            enabled = !isRefreshing && searchQuery.isNotBlank(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                        ) {
                            Text("全站搜索", fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }

                // 商品分类 Tab
                SecondaryScrollableTabRow(
                    selectedTabIndex = selectedTabIndex,
                    edgePadding = 16.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    categories.forEachIndexed { index, (name, _) ->
                        Tab(
                            selected = selectedTabIndex == index,
                            onClick = { selectedTabIndex = index },
                            text = { Text(name, fontSize = 14.sp, maxLines = 1) }
                        )
                    }
                }

                // "全部商品"积分区间子 Tab
                if (categories[selectedTabIndex].second == ALL_GOODS_DELIVERY_ID) {
                    SecondaryScrollableTabRow(
                        selectedTabIndex = currentZone,
                        edgePadding = 16.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        MEMBER_ZONE_NAMES.forEachIndexed { index, name ->
                            Tab(
                                selected = currentZone == index,
                                onClick = { onZoneSelected(index) },
                                text = { Text(name, fontSize = 12.sp, maxLines = 1) }
                            )
                        }
                    }
                }

                // 可折叠商品参数配置面板
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable { paramsExpanded = !paramsExpanded }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "商品参数配置",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (!paramsExpanded && itemId.isNotEmpty()) {
                                    Text(
                                        text = "ID: $itemId · ${verifyPoint.ifEmpty { "0" }}分 · 数量 ${quantityNumber.ifEmpty { "1" }}",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Rounded.ExpandMore,
                                contentDescription = if (paramsExpanded) "收起参数" else "展开参数",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(20.dp)
                                    .graphicsLayer { rotationZ = paramsChevronRotation }
                            )
                        }

                        AnimatedVisibility(
                            visible = paramsExpanded,
                            enter = expandVertically(spring(dampingRatio = 0.85f, stiffness = 420f)) + fadeIn(tween(150)),
                            exit = shrinkVertically(spring(dampingRatio = 0.85f, stiffness = 420f)) + fadeOut(tween(120))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
                            ) {
                                CompactOutlinedField(
                                    value = itemId,
                                    onValueChange = onItemIdChange,
                                    hint = "商品 ID / 权益 ID",
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1.1f)) {
                                        Text("积分", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Spacer(modifier = Modifier.height(2.dp))
                                        CompactOutlinedField(
                                            value = verifyPoint,
                                            onValueChange = onVerifyPointChange,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1.1f)) {
                                        Text("规格 ID", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Spacer(modifier = Modifier.height(2.dp))
                                        CompactOutlinedField(
                                            value = skuId,
                                            onValueChange = onSkuIdChange,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    Column(modifier = Modifier.weight(0.75f)) {
                                        Text("数量", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Spacer(modifier = Modifier.height(2.dp))
                                        CompactOutlinedField(
                                            value = quantityNumber,
                                            onValueChange = onQuantityNumberChange,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }

                                if (selectedSkuIds.size > 1) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = "规格选择",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        selectedSkuIds.forEach { specStr ->
                                            val parts = specStr.split("|")
                                            if (parts.size >= 3) {
                                                val sId = parts[0]
                                                val sPrice = parts[1]
                                                val sPoints = parts[2]
                                                FilterChip(
                                                    selected = skuId == sId,
                                                    onClick = {
                                                        onSkuIdChange(sId)
                                                        onVerifyPointChange(sPoints)
                                                        if (showScheduleDialog) {
                                                            onScheduleSkuIdChange(sId)
                                                            onSchedulePointsChange(sPoints)
                                                        }
                                                    },
                                                    label = {
                                                        Text(
                                                            "${sPoints}分+${sPrice}元",
                                                            fontSize = 11.sp,
                                                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                                                        )
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }

                                if (verifyPoint.isNotEmpty() && itemId.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                val alipaySchemeUrl = "alipays://platformapi/startapp?appId=20000067&url=${Uri.encode(generatedUrl)}"
                                                try {
                                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(alipaySchemeUrl)).apply {
                                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    }
                                                    context.startActivity(intent)
                                                } catch (e: Exception) {
                                                    Toast.makeText(context, "无法唤起支付宝: ${e.message}", Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("打开页面", fontSize = 12.sp, maxLines = 1)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                clipboardManager.setText(AnnotatedString(generatedUrl))
                                                Toast.makeText(context, "直链已复制", Toast.LENGTH_SHORT).show()
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("复制直链", fontSize = 12.sp, maxLines = 1)
                                        }
                                        Button(
                                            onClick = {
                                                onScheduleItemIdChange(itemId)
                                                onScheduleSkuIdChange(skuId)
                                                onSchedulePointsChange(verifyPoint)
                                                onScheduleNameChange("自定义商品")
                                                onScheduleTypeChange(SECKILL_MODE_RPC)
                                                scheduleTimePrefill(selectedExchangeStart)
                                                onShowScheduleDialogChange(true)
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                            modifier = Modifier.weight(1.1f)
                                        ) {
                                            Text("定时 RPC", fontSize = 12.sp, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 商品列表（带右侧拖拽滚动条）
                Box(modifier = Modifier.weight(1f)) {
                    if (filteredGoods.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = if (isRefreshing) "正在同步商品列表..." else "暂无商品数据",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 14.sp
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Button(
                                    onClick = { onRefresh(categories[selectedTabIndex].second, currentPage) },
                                    enabled = !isRefreshing
                                ) {
                                    Text("同步列表")
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            state = goodsListState,
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(start = 16.dp, end = 24.dp, top = 4.dp, bottom = 12.dp)
                        ) {
                            items(filteredGoods, key = { it.benefitId + "_" + it.itemId }) { good ->
                                GoodItemRow(
                                    good = good,
                                    onSelect = {
                                        onItemIdChange(good.itemId)
                                        onVerifyPointChange(good.points.toString())
                                        onSkuIdChange(good.skuId)
                                        onActiveBenefitIdChange(good.benefitId)
                                        onSelectedSkuIdsChange(good.skuIds)
                                        selectedExchangeStart = good.exchangeStartTime
                                        paramsExpanded = true

                                        if (good.skuId == "-1") {
                                            Toast.makeText(context, "正在查询规格...", Toast.LENGTH_SHORT).show()
                                            val intent = Intent("com.eg.android.AlipayGphone.sesame.memberOperation").apply {
                                                putExtra("operation", "QUERY_BENEFIT_DETAIL")
                                                putExtra("benefitId", good.benefitId)
                                            }
                                            context.sendBroadcast(intent)
                                        }
                                    },
                                    onDirectJump = { onDirectJump(good, quantityNumber.toIntOrNull() ?: 1) },
                                    onScheduleRpc = {
                                        onScheduleItemIdChange(good.itemId)
                                        onScheduleSkuIdChange(good.skuId)
                                        onSchedulePointsChange(good.points.toString())
                                        onScheduleNameChange(good.name)
                                        onScheduleTypeChange(SECKILL_MODE_RPC)
                                        onActiveBenefitIdChange(good.benefitId)
                                        onSelectedSkuIdsChange(good.skuIds)
                                        selectedExchangeStart = good.exchangeStartTime

                                        if (good.skuId == "-1") {
                                            val intent = Intent("com.eg.android.AlipayGphone.sesame.memberOperation").apply {
                                                putExtra("operation", "QUERY_BENEFIT_DETAIL")
                                                putExtra("benefitId", good.benefitId)
                                            }
                                            context.sendBroadcast(intent)
                                        }
                                        scheduleTimePrefill(good.exchangeStartTime)
                                        onShowScheduleDialogChange(true)
                                    }
                                )
                            }
                        }
                        FastScrollbar(
                            lazyListState = goodsListState,
                            totalItems = filteredGoods.size,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(vertical = 4.dp)
                        )
                    }
                }

                // 分页栏（仅"全部商品"）
                if (categories[selectedTabIndex].second == ALL_GOODS_DELIVERY_ID) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (currentPage > 1) {
                                    val prevPage = currentPage - 1
                                    onPageChange(prevPage)
                                    onRefresh(categories[selectedTabIndex].second, prevPage)
                                }
                            },
                            enabled = currentPage > 1 && !isRefreshing,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text("上一页", fontSize = 12.sp)
                        }
                        Text(
                            text = "第 $currentPage 页",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                        )
                        OutlinedButton(
                            onClick = {
                                val nextPage = currentPage + 1
                                onPageChange(nextPage)
                                onRefresh(categories[selectedTabIndex].second, nextPage)
                            },
                            enabled = !isRefreshing && goodsList.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text("下一页", fontSize = 12.sp)
                        }
                    }
                }
            } else {
                // 独立「排期管理」标签页
                Box(modifier = Modifier.weight(1f)) {
                    if (seckillTasks.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.size(40.dp)
                                )
                                Text(
                                    text = "暂无排期任务",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "在商品列表点击「排期」添加后台 RPC 任务",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            state = tasksListState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 24.dp, top = 12.dp, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(seckillTasks) { task ->
                                val taskType = task.optString("type", SECKILL_MODE_RPC)
                                val isLegacyH5 = taskType.equals("H5", ignoreCase = true)
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = task.optString("name", "未命名"),
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = task.optString("seckillTime", "-"),
                                                style = MaterialTheme.typography.bodySmall.merge(
                                                    TextStyle(fontFeatureSettings = "tnum")
                                                ),
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Text(
                                                text = buildString {
                                                    append(if (isLegacyH5) "旧版 H5（已停用，请重排 RPC）" else "后台 RPC")
                                                    append(" · 数量 ${task.optInt("number", 1)}")
                                                    val id = task.optString("itemId")
                                                    if (id.isNotEmpty()) append(" · ID $id")
                                                },
                                                style = MaterialTheme.typography.bodySmall.merge(
                                                    TextStyle(fontFeatureSettings = "tnum")
                                                ),
                                                color = if (isLegacyH5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        IconButton(onClick = { pendingDeleteTask = task }) {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = "删除排期",
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        FastScrollbar(
                            lazyListState = tasksListState,
                            totalItems = seckillTasks.size,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(vertical = 12.dp)
                        )
                    }
                }
            }
        }
    }

    pendingDeleteTask?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteTask = null },
            title = { Text("取消排期任务", fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    text = "确定取消「${target.optString("name", "未命名")}」在 ${target.optString("seckillTime", "-")} 的排期吗？",
                    modifier = Modifier.verticalScroll(rememberScrollState())
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteTask = null
                        val newTasks = seckillTasks.filter { it !== target }
                        saveTasks(newTasks)
                        Toast.makeText(context, "已取消排期任务", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text("确认取消", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteTask = null }) {
                    Text("保留")
                }
            }
        )
    }

    // 定时秒杀配置弹窗（仅后台 RPC）
    if (showScheduleDialog) {
        Dialog(onDismissRequest = { onShowScheduleDialogChange(false) }) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 6.dp
            ) {
                Column(
                    modifier = Modifier
                        .padding(20.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "添加定时秒杀",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = scheduleName,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "执行方式：后台 RPC · ID: ${scheduleItemId.ifEmpty { "-" }} · SKU: $scheduleSkuId",
                            style = MaterialTheme.typography.bodySmall.merge(
                                TextStyle(fontFeatureSettings = "tnum")
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (activeBenefitId.isEmpty()) {
                            Text(
                                text = "当前未关联权益 ID（benefitId），请先从商品列表中选择商品",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    OutlinedTextField(
                        value = scheduleTimeStr,
                        onValueChange = onScheduleTimeStrChange,
                        label = { Text("执行时间 (yyyy-MM-dd HH:mm:ss)") },
                        textStyle = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    if (selectedSkuIds.size > 1) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "规格选择",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                selectedSkuIds.forEach { specStr ->
                                    val parts = specStr.split("|")
                                    if (parts.size >= 3) {
                                        val sId = parts[0]
                                        val sPrice = parts[1]
                                        val sPoints = parts[2]
                                        FilterChip(
                                            selected = scheduleSkuId == sId,
                                            onClick = {
                                                onScheduleSkuIdChange(sId)
                                                onSchedulePointsChange(sPoints)
                                                onSkuIdChange(sId)
                                                onVerifyPointChange(sPoints)
                                            },
                                            label = {
                                                Text(
                                                    "${sPoints}分+${sPrice}元",
                                                    fontSize = 11.sp,
                                                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val presetTime = { offset: Int, hour: Int ->
                        val cal = Calendar.getInstance()
                        cal.add(Calendar.DAY_OF_YEAR, offset)
                        cal.set(Calendar.HOUR_OF_DAY, hour)
                        cal.set(Calendar.MINUTE, 0)
                        cal.set(Calendar.SECOND, 0)
                        onScheduleTimeStrChange(TimeUtil.DATE_TIME_FORMAT_THREAD_LOCAL.get()!!.format(cal.time))
                    }

                    Text(
                        text = "快捷时间",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(10, 14, 20).forEach { hour ->
                                OutlinedButton(
                                    onClick = { presetTime(0, hour) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        "今日 $hour:00",
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                                    )
                                }
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(10, 14, 20).forEach { hour ->
                                OutlinedButton(
                                    onClick = { presetTime(1, hour) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        "明日 $hour:00",
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { onShowScheduleDialogChange(false) }) {
                            Text("取消")
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                try {
                                    val sdf = TimeUtil.DATE_TIME_FORMAT_THREAD_LOCAL.get()!!
                                    val date = sdf.parse(scheduleTimeStr)
                                    if (date == null) {
                                        Toast.makeText(context, "日期格式错误", Toast.LENGTH_SHORT).show()
                                        return@Button
                                    }
                                    val timeMillis = date.time
                                    if (timeMillis <= System.currentTimeMillis()) {
                                        Toast.makeText(context, "执行时间不能早于当前时间", Toast.LENGTH_SHORT).show()
                                        return@Button
                                    }
                                    if (activeBenefitId.isEmpty()) {
                                        Toast.makeText(context, "缺少权益 ID，请从商品列表选择", Toast.LENGTH_SHORT).show()
                                        return@Button
                                    }

                                    val numVal = quantityNumber.toIntOrNull() ?: 1
                                    val newTask = JSONObject().apply {
                                        put("benefitId", activeBenefitId)
                                        put("itemId", scheduleItemId)
                                        put("skuId", scheduleSkuId)
                                        put("points", schedulePoints.toIntOrNull() ?: 0)
                                        put("name", scheduleName)
                                        put("seckillTime", scheduleTimeStr)
                                        put("timeMillis", timeMillis)
                                        put("type", SECKILL_MODE_RPC)
                                        put("number", numVal)
                                    }

                                    val list = seckillTasks.toMutableList()
                                    list.removeAll { it.optString("itemId") == scheduleItemId && it.optLong("timeMillis") == timeMillis }
                                    list.add(newTask)
                                    list.sortBy { it.optLong("timeMillis") }

                                    saveTasks(list)
                                    onShowScheduleDialogChange(false)
                                    Toast.makeText(context, "已加入 RPC 排期", Toast.LENGTH_SHORT).show()
                                } catch (e: Exception) {
                                    Toast.makeText(context, "时间解析失败: ${e.message}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        ) {
                            Text("确认排期")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GoodItemRow(
    good: MemberGood,
    onSelect: () -> Unit,
    onDirectJump: () -> Unit,
    onScheduleRpc: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onSelect),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = good.name,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (good.exchangeStartTime > 0) {
                    Text(
                        text = "开抢 ${TimeUtil.getFormattedDate("MM-dd HH:mm", Date(good.exchangeStartTime))}",
                        fontSize = 11.sp,
                        maxLines = 1,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                        color = if (good.exchangeStartTime > System.currentTimeMillis()) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Text(
                    text = "${good.points}分 + ${good.price}元",
                    fontSize = 11.sp,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                val meta = buildString {
                    if (good.itemId.isNotEmpty()) append("ID ${good.itemId}")
                    if (good.skuId != "-1") {
                        if (isNotEmpty()) append(" · ")
                        append(if (good.skuIds.size > 1) "${good.skuIds.size} 规格" else "SKU ${good.skuId}")
                    }
                }
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        fontSize = 10.sp,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = onDirectJump,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.heightIn(min = 36.dp)
                ) {
                    Text("直达", fontSize = 11.sp, maxLines = 1)
                }
                Button(
                    onClick = onScheduleRpc,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.heightIn(min = 36.dp)
                ) {
                    Text("排期", fontSize = 11.sp, maxLines = 1)
                }
            }
        }
    }
}
