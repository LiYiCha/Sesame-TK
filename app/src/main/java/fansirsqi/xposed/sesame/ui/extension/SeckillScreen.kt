package fansirsqi.xposed.sesame.ui.extension

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import fansirsqi.xposed.sesame.task.otherTask2.SeckillScheduler
import fansirsqi.xposed.sesame.util.Files
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import androidx.compose.ui.platform.LocalLocale
import fansirsqi.xposed.sesame.ui.theme.app.SesameTheme

// 会员商品分类 Tab（deliveryId 对齐 temp/会员商品.log）
private val MEMBER_CATEGORIES = listOf(
    "日常抢兑" to "94000SR2025120515775004",
    "万分好物" to "94000SR2025120515776001",
    "联名周边" to "94000SR2025120515776002",
    "全部商品" to "94000SR2023102305988003"
)

// "全部商品"的 deliveryId（与 ExtendHandle 的 ALL_GOODS_DELIVERY_ID 保持一致）
private const val ALL_GOODS_DELIVERY_ID = "94000SR2023102305988003"

// "全部商品"的积分区间子 Tab（对齐 queryDeliveryZoneDetail 的 lowerPoint/upperPoint）
private val MEMBER_ZONE_NAMES = listOf("0-501分", "501-3000分", "3001-10000分", "10000分+")

// 描边输入框：基于 BasicTextField + DecorationBox，高度由 contentPadding 控制约 38dp，
@Composable
private fun CompactOutlinedField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String? = null,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Number
) {
    val interactionSource = remember { MutableInteractionSource() }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = LocalTextStyle.current.copy(fontSize = 12.sp),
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
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                placeholder = if (hint != null) {
                    { Text(hint, fontSize = 11.sp) }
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

    var selectedTabIndex by remember { mutableStateOf(0) }
    var generatedUrl by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    // 当前选中商品的开抢时间（nextExchangeStartTime），用于排期预填
    var selectedExchangeStart by remember { mutableStateOf(0L) }

    val scheduleTimePrefill: (Long) -> Unit = { startMillis ->
        val sdf = fansirsqi.xposed.sesame.util.TimeUtil.DATE_TIME_FORMAT_THREAD_LOCAL.get()!!
        if (startMillis > System.currentTimeMillis()) {
            onScheduleTimeStrChange(sdf.format(java.util.Date(startMillis)))
        } else {
            // 缓存时间已过期（列表是旧数据），回退到下一个整点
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

    // Filtered list
    val filteredGoods = remember(goodsList, allCachedGoods, searchQuery, isSearchMode) {
        if (searchQuery.isEmpty()) {
            goodsList
        } else {
            // 服务端搜索模式：在搜索结果内过滤；本地搜索：跨全部分类缓存过滤
            val scope = if (isSearchMode) goodsList else allCachedGoods
            scope.filter { it.name.contains(searchQuery, ignoreCase = true) || it.itemId.contains(searchQuery) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("会员商品", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { onRefresh(categories[selectedTabIndex].second, currentPage) },
                        enabled = !isRefreshing
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "同步商品")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            // Categories Tab
            ScrollableTabRow(
                selectedTabIndex = selectedTabIndex,
                edgePadding = 16.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                categories.forEachIndexed { index, (name, _) ->
                    Tab(
                        selected = selectedTabIndex == index,
                        onClick = { selectedTabIndex = index },
                        text = { Text(name, fontSize = 14.sp) }
                    )
                }
            }

            // Outer Scrollable Layout
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                // Manual input card
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text("手动配置商品参数", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Spacer(modifier = Modifier.height(4.dp))
                        CompactOutlinedField(
                            value = itemId,
                            onValueChange = onItemIdChange,
                            hint = "商品 ID / 权益 ID (itemId)",
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(modifier = Modifier.weight(1.1f)) {
                                Text("所需积分", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(modifier = Modifier.height(2.dp))
                                CompactOutlinedField(
                                    value = verifyPoint,
                                    onValueChange = onVerifyPointChange,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Column(modifier = Modifier.weight(1.1f)) {
                                Text("规格 ID", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(modifier = Modifier.height(2.dp))
                                CompactOutlinedField(
                                    value = skuId,
                                    onValueChange = onSkuIdChange,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Column(modifier = Modifier.weight(0.8f)) {
                                Text("数量", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(modifier = Modifier.height(2.dp))
                                CompactOutlinedField(
                                    value = quantityNumber,
                                    onValueChange = onQuantityNumberChange,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        // Specification Chips Selector
                        if (selectedSkuIds.size > 1) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("已发现该商品有多个规格，点击快速选择：", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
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
                                        val isSelected = skuId == sId
                                        
                                        FilterChip(
                                            selected = isSelected,
                                            onClick = {
                                                onSkuIdChange(sId)
                                                onVerifyPointChange(sPoints)
                                                // Sync to schedule dialog if visible
                                                if (showScheduleDialog) {
                                                    onScheduleSkuIdChange(sId)
                                                    onSchedulePointsChange(sPoints)
                                                }
                                            },
                                            label = { Text("${sPoints}分 + ${sPrice}元", fontSize = 11.sp) }
                                        )
                                    }
                                }
                            }
                        }
                        
                        if (verifyPoint.isNotEmpty() && itemId.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("快捷秒杀控制面板已就绪", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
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
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("立即跳转", fontSize = 12.sp)
                                }
                                Button(
                                    onClick = {
                                        clipboardManager.setText(AnnotatedString(generatedUrl))
                                        Toast.makeText(context, "直链已复制！", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("复制直链", fontSize = 12.sp)
                                }
                                Button(
                                    onClick = {
                                        onScheduleItemIdChange(itemId)
                                        onScheduleSkuIdChange(skuId)
                                        onSchedulePointsChange(verifyPoint)
                                        onScheduleNameChange("自定义秒杀商品")
                                        onScheduleTypeChange("H5")
                                        scheduleTimePrefill(selectedExchangeStart)
                                        onShowScheduleDialogChange(true)
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                                    modifier = Modifier.weight(1.2f)
                                ) {
                                    Text("定时秒杀", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                // Search Box
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = {
                            searchQuery = it
                            onSearchQueryChange(it)
                        },
                        placeholder = { Text("搜索本地缓存的商品...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = "搜索") },
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 4.dp),
                        shape = RoundedCornerShape(8.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Button(
                        onClick = { onServerSearch(searchQuery) },
                        enabled = !isRefreshing,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
                    ) {
                        Text("服务端搜索", fontSize = 12.sp)
                    }
                }

                // "全部商品"积分区间子 Tab（各分区独立翻页）
                if (categories[selectedTabIndex].second == ALL_GOODS_DELIVERY_ID) {
                    ScrollableTabRow(
                        selectedTabIndex = currentZone,
                        edgePadding = 8.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        MEMBER_ZONE_NAMES.forEachIndexed { index, name ->
                            Tab(
                                selected = currentZone == index,
                                onClick = { onZoneSelected(index) },
                                text = { Text(name, fontSize = 11.sp) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                }

                // Goods List Container
                Box(modifier = Modifier.weight(1f)) {
                    if (filteredGoods.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(if (isRefreshing) "正在同步支付宝商品列表..." else "没有找到商品", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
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
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            items(filteredGoods) { good ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .clickable {
                                            onItemIdChange(good.itemId)
                                            onVerifyPointChange(good.points.toString())
                                            onSkuIdChange(good.skuId)
                                            onActiveBenefitIdChange(good.benefitId)
                                            onSelectedSkuIdsChange(good.skuIds)
                                            selectedExchangeStart = good.exchangeStartTime
                                            
                                            // Trigger automatic background SKU lookup
                                            if (good.skuId == "-1") {
                                                Toast.makeText(context, "正在查询规格...", Toast.LENGTH_SHORT).show()
                                                val intent = Intent("com.eg.android.AlipayGphone.sesame.memberOperation").apply {
                                                    putExtra("operation", "QUERY_BENEFIT_DETAIL")
                                                    putExtra("benefitId", good.benefitId)
                                                }
                                                context.sendBroadcast(intent)
                                            }
                                        }
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(good.name, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
                                        Spacer(modifier = Modifier.height(2.dp))
                                        if (good.exchangeStartTime > 0) {
                                            Text(
                                                "开抢: ${fansirsqi.xposed.sesame.util.TimeUtil.getFormattedDate("MM-dd HH:mm", java.util.Date(good.exchangeStartTime))}",
                                                fontSize = 10.sp,
                                                maxLines = 1,
                                                color = if (good.exchangeStartTime > System.currentTimeMillis()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                        }
                                        Row {
                                            Text("ID: ${good.itemId}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("积分: ${good.points} + ${good.price}元", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        if (good.skuId != "-1") {
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                if (good.skuIds.size > 1) "规格: ${good.skuIds.size}个" else "SKU: ${good.skuId}",
                                                fontSize = 10.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Button(
                                            onClick = {
                                                // 无规格的实物商品由 Activity 先自动查规格，回包后自动进入结算页
                                                onDirectJump(good, quantityNumber.toIntOrNull() ?: 1)
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                            modifier = Modifier.height(28.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
                                        ) {
                                            Text("直达", fontSize = 10.sp)
                                        }
                                        Button(
                                            onClick = {
                                                onScheduleItemIdChange(good.itemId)
                                                onScheduleSkuIdChange(good.skuId)
                                                onSchedulePointsChange(good.points.toString())
                                                onScheduleNameChange(good.name)
                                                onScheduleTypeChange("H5")
                                                onActiveBenefitIdChange(good.benefitId)
                                                onSelectedSkuIdsChange(good.skuIds)
                                                selectedExchangeStart = good.exchangeStartTime
                                                
                                                // Trigger background SKU resolution
                                                if (good.skuId == "-1") {
                                                    val intent = Intent("com.eg.android.AlipayGphone.sesame.memberOperation").apply {
                                                        putExtra("operation", "QUERY_BENEFIT_DETAIL")
                                                        putExtra("benefitId", good.benefitId)
                                                    }
                                                    context.sendBroadcast(intent)
                                                }

                                                scheduleTimePrefill(good.exchangeStartTime)
                                                onShowScheduleDialogChange(true)
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                            modifier = Modifier.height(28.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary)
                                        ) {
                                            Text("秒杀", fontSize = 10.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Pagination (For master list "全部商品")
                if (categories[selectedTabIndex].second == ALL_GOODS_DELIVERY_ID) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                if (currentPage > 1) {
                                    val prevPage = currentPage - 1
                                    onPageChange(prevPage)
                                    onRefresh(categories[selectedTabIndex].second, prevPage)
                                }
                            },
                            enabled = currentPage > 1 && !isRefreshing,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text("上一页", fontSize = 11.sp)
                        }
                        Text("第 $currentPage 页", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Button(
                            onClick = {
                                val nextPage = currentPage + 1
                                onPageChange(nextPage)
                                onRefresh(categories[selectedTabIndex].second, nextPage)
                            },
                            enabled = !isRefreshing && goodsList.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text("下一页", fontSize = 11.sp)
                        }
                    }
                }

                // Active Tasks List Card
                if (seckillTasks.isNotEmpty()) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp)
                            .heightIn(max = 180.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("⏰ 计划中的秒杀任务：", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Spacer(modifier = Modifier.height(4.dp))
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                items(seckillTasks) { task ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(MaterialTheme.colorScheme.surface)
                                            .padding(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(task.optString("name", "未命名"), fontSize = 12.sp, maxLines = 1, fontWeight = FontWeight.SemiBold)
                                            Text("时间: ${task.optString("seckillTime")} | 模式: ${task.optString("type")} | 数量: ${task.optInt("number", 1)} | ID: ${task.optString("itemId")}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        IconButton(
                                            onClick = {
                                                val newTasks = seckillTasks.filter { it !== task }
                                                saveTasks(newTasks)
                                                Toast.makeText(context, "秒杀任务已取消", Toast.LENGTH_SHORT).show()
                                            },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = "取消任务", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Schedule Config Dialog Overlay
    if (showScheduleDialog) {
        Dialog(onDismissRequest = { onShowScheduleDialogChange(false) }) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .padding(16.dp)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("设定秒杀定时任务", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("商品: $scheduleName", fontSize = 13.sp, maxLines = 1)
                    Text("ID: $scheduleItemId | SKU: $scheduleSkuId", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(modifier = Modifier.height(12.dp))

                    // Mode Selector Row
                    Text("选择秒杀模式：", fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Start))
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onScheduleTypeChange("H5") },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (scheduleType == "H5") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = if (scheduleType == "H5") MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier.weight(1f).height(36.dp)
                        ) {
                            Text("前台 H5 (实物)", fontSize = 11.sp)
                        }
                        Button(
                            onClick = { onScheduleTypeChange("RPC") },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (scheduleType == "RPC") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = if (scheduleType == "RPC") MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier.weight(1f).height(36.dp)
                        ) {
                            Text("RPC(非需支付)", fontSize = 11.sp)
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedTextField(
                        value = scheduleTimeStr,
                        onValueChange = onScheduleTimeStrChange,
                        label = { Text("设定秒杀时间 (yyyy-MM-dd HH:mm:ss)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    
                    // Specification Chips Selector inside Schedule Dialog
                    if (selectedSkuIds.size > 1) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("选择秒杀规格：", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.Start))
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
                                    val isSelected = scheduleSkuId == sId
                                    
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = {
                                            onScheduleSkuIdChange(sId)
                                            onSchedulePointsChange(sPoints)
                                            // Sync back to manual input fields
                                            onSkuIdChange(sId)
                                            onVerifyPointChange(sPoints)
                                        },
                                        label = { Text("${sPoints}分 + ${sPrice}元", fontSize = 11.sp) }
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    
                    // Quick Time Presets Helper
                    val presetTime = { offset: Int, hour: Int ->
                        val cal = Calendar.getInstance()
                        cal.add(Calendar.DAY_OF_YEAR, offset)
                        cal.set(Calendar.HOUR_OF_DAY, hour)
                        cal.set(Calendar.MINUTE, 0)
                        cal.set(Calendar.SECOND, 0)
                        onScheduleTimeStrChange(fansirsqi.xposed.sesame.util.TimeUtil.DATE_TIME_FORMAT_THREAD_LOCAL.get()!!.format(cal.time))
                    }

                    Text("快速选择时间：", fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Start))
                    Spacer(modifier = Modifier.height(4.dp))
                    
                    // Presets Layout
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(onClick = { presetTime(0, 10) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), modifier = Modifier.weight(1f).height(28.dp)) {
                                Text("今日 10:00", fontSize = 10.sp)
                            }
                            Button(onClick = { presetTime(0, 14) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), modifier = Modifier.weight(1f).height(28.dp)) {
                                Text("今日 14:00", fontSize = 10.sp)
                            }
                            Button(onClick = { presetTime(0, 20) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), modifier = Modifier.weight(1f).height(28.dp)) {
                                Text("今日 20:00", fontSize = 10.sp)
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(onClick = { presetTime(1, 10) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), modifier = Modifier.weight(1f).height(28.dp)) {
                                Text("明日 10:00", fontSize = 10.sp)
                            }
                            Button(onClick = { presetTime(1, 14) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), modifier = Modifier.weight(1f).height(28.dp)) {
                                Text("明日 14:00", fontSize = 10.sp)
                            }
                            Button(onClick = { presetTime(1, 20) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), modifier = Modifier.weight(1f).height(28.dp)) {
                                Text("明日 20:00", fontSize = 10.sp)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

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
                                    val sdf = fansirsqi.xposed.sesame.util.TimeUtil.DATE_TIME_FORMAT_THREAD_LOCAL.get()!!
                                    val date = sdf.parse(scheduleTimeStr)
                                    if (date == null) {
                                        Toast.makeText(context, "日期格式错误", Toast.LENGTH_SHORT).show()
                                        return@Button
                                    }
                                    val timeMillis = date.time
                                    if (timeMillis <= System.currentTimeMillis()) {
                                        Toast.makeText(context, "设定的时间不能早于当前时间", Toast.LENGTH_SHORT).show()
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
                                        put("type", scheduleType)
                                        put("number", numVal)
                                    }

                                    val list = seckillTasks.toMutableList()
                                    // Remove duplicates of same itemId and time
                                    list.removeAll { it.optString("itemId") == scheduleItemId && it.optLong("timeMillis") == timeMillis }
                                    list.add(newTask)
                                    // Sort by time
                                    list.sortBy { it.optLong("timeMillis") }
                                    
                                    saveTasks(list)
                                    onShowScheduleDialogChange(false)
                                    Toast.makeText(context, "⏰ 秒杀任务排期成功！", Toast.LENGTH_SHORT).show()

                                } catch (e: Exception) {
                                    Toast.makeText(context, "解析错误: ${e.message}", Toast.LENGTH_SHORT).show()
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
