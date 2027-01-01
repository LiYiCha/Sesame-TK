package fansirsqi.xposed.sesame.ui.components.device

import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fansirsqi.xposed.sesame.ui.theme.app.HolidayTheme
import kotlinx.coroutines.launch

@Composable
internal fun DeviceInfoWelcomePage(
    holidayColors: HolidayTheme.ThemeColors?,
    themeMode: String,
    customColor: String,
    oneWord: String?,
    isEcoEnabled: Boolean,
    accentColor: Color,
    brandColor: Color,
    containerColor: Color,
    onShowLinePicker: () -> Unit,
    onShowAnimalPicker: () -> Unit,
    onShowThemeDialog: () -> Unit
) {
    val context = LocalContext.current
                            val timePhase = HolidayTheme.getCurrentTimePhase()
                            val dynamicGreeting = when (timePhase) {
                                "dawn" -> "早安"
                                "day" -> "午安"
                                "sunset" -> "傍晚好"
                                "midnight" -> "夜深了"
                                else -> "欢迎"
                            }
                            val holidayTitle = holidayColors?.title ?: dynamicGreeting
                            val holidayStory = holidayColors?.story ?: "蒹葭苍苍，白露为霜。所谓伊人，在水一方。"

                            val coroutineScope = rememberCoroutineScope()
                            var animType by remember { mutableStateOf(0) }
                            val iconScale = remember { androidx.compose.animation.core.Animatable(1f) }
                            val iconRotation = remember { androidx.compose.animation.core.Animatable(0f) }
                            val iconFlip = remember { androidx.compose.animation.core.Animatable(0f) }

                            var animalAnimType by remember { mutableStateOf(0) }
                            val animalScale = remember { androidx.compose.animation.core.Animatable(1f) }
                            val animalRotation = remember { androidx.compose.animation.core.Animatable(0f) }
                            val animalFlip = remember { androidx.compose.animation.core.Animatable(0f) }

                            Box(
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Surface(
                                        color = containerColor,
                                        shape = CircleShape,
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            if (isEcoEnabled && fansirsqi.xposed.sesame.ui.theme.app.EcosystemManager.currentLineIcon != null) {
                                                Box(
                                                    modifier = Modifier.pointerInput(Unit) {
                                                        detectTapGestures(
                                                            onTap = { 
                                                                if (animType == 0) {
                                                                    animType = (1..3).random()
                                                                    coroutineScope.launch {
                                                                        when (animType) {
                                                                            1 -> { iconScale.animateTo(0.6f,
                                                                                tween(100)
                                                                            ); iconScale.animateTo(1.3f, androidx.compose.animation.core.spring(dampingRatio = 0.4f)); iconScale.animateTo(1f) }
                                                                            2 -> { iconRotation.animateTo(-30f,
                                                                                tween(50)
                                                                            ); iconRotation.animateTo(30f,
                                                                                tween(100)
                                                                            ); iconRotation.animateTo(0f, androidx.compose.animation.core.spring()) }
                                                                            3 -> { iconFlip.animateTo(360f,
                                                                                tween(500)
                                                                            ); iconFlip.snapTo(0f) }
                                                                        }
                                                                        animType = 0
                                                                    }
                                                                }
                                                            },
                                                            onLongPress = { onShowLinePicker() }
                                                        )
                                                    },
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    coil.compose.AsyncImage(
                                                        model = coil.request.ImageRequest.Builder(context)
                                                            .data(fansirsqi.xposed.sesame.ui.theme.app.EcosystemManager.currentLineIcon)
                                                            .apply {
                                                                if (fansirsqi.xposed.sesame.ui.theme.app.EcosystemManager.currentLineIcon?.endsWith(".svg", ignoreCase = true) == true) {
                                                                    decoderFactory(coil.decode.SvgDecoder.Factory())
                                                                }
                                                            }
                                                            .build(),
                                                        contentDescription = "Ecosystem Line Icon",
                                                        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(MaterialTheme.colorScheme.onPrimaryContainer),
                                                        alpha = 0.8f,
                                                        modifier = Modifier.size(20.dp).graphicsLayer { scaleX = iconScale.value; scaleY = iconScale.value; rotationZ = iconRotation.value; rotationY = iconFlip.value }
                                                    )
                                                }
                                            } else {
                                                Icon(
                                                    Icons.Rounded.Spa,
                                                    contentDescription = null,
                                                    tint = brandColor,
                                                    modifier = Modifier.size(20.dp).graphicsLayer { scaleX = iconScale.value; scaleY = iconScale.value; rotationZ = iconRotation.value; rotationY = iconFlip.value }.pointerInput(Unit) {
                                                        detectTapGestures(
                                                            onTap = { 
                                                                if (animType == 0) {
                                                                    animType = (1..3).random()
                                                                    coroutineScope.launch {
                                                                        when (animType) {
                                                                            1 -> { iconScale.animateTo(0.6f,
                                                                                tween(100)
                                                                            ); iconScale.animateTo(1.3f, androidx.compose.animation.core.spring(dampingRatio = 0.4f)); iconScale.animateTo(1f) }
                                                                            2 -> { iconRotation.animateTo(-30f,
                                                                                tween(50)
                                                                            ); iconRotation.animateTo(30f,
                                                                                tween(100)
                                                                            ); iconRotation.animateTo(0f, androidx.compose.animation.core.spring()) }
                                                                            3 -> { iconFlip.animateTo(360f,
                                                                                tween(500)
                                                                            ); iconFlip.snapTo(0f) }
                                                                        }
                                                                        animType = 0
                                                                    }
                                                                }
                                                            },
                                                            onLongPress = { onShowLinePicker() }
                                                        )
                                                    }
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            text = holidayTitle,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = accentColor
                                        )
                                        Text(
                                            text = "每日寄语与节日时间表",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = accentColor.copy(alpha = 0.6f)
                                        )
                                    }
                                }
                                
                                Spacer(modifier = Modifier.height(16.dp))
                                
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(130.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .matchParentSize()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(containerColor.copy(alpha = 0.25f))
                                    )
                                    Column(
                                        modifier = Modifier.fillMaxSize().padding(12.dp),
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Text(
                                            text = holidayStory,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = accentColor.copy(alpha = 0.85f),
                                            lineHeight = 20.sp
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = "📆 下一节日：${HolidayTheme.getNextHolidayInfo()}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = brandColor
                                        )
                                    }
                                    if (isEcoEnabled) {
                                        Box(
                                            modifier = Modifier.align(Alignment.BottomEnd).offset(x = 10.dp, y = 10.dp).pointerInput(Unit) {
                                                detectTapGestures(
                                                    onTap = { 
                                                        if (animalAnimType == 0) {
                                                            animalAnimType = (1..3).random()
                                                            coroutineScope.launch {
                                                                when (animalAnimType) {
                                                                    1 -> { animalScale.animateTo(0.6f,
                                                                        tween(100)
                                                                    ); animalScale.animateTo(1.3f, androidx.compose.animation.core.spring(dampingRatio = 0.4f)); animalScale.animateTo(1f) }
                                                                    2 -> { animalRotation.animateTo(-30f,
                                                                        tween(50)
                                                                    ); animalRotation.animateTo(30f,
                                                                        tween(100)
                                                                    ); animalRotation.animateTo(0f, androidx.compose.animation.core.spring()) }
                                                                    3 -> { animalFlip.animateTo(360f,
                                                                        tween(500)
                                                                    ); animalFlip.snapTo(0f) }
                                                                }
                                                                animalAnimType = 0
                                                            }
                                                        }
                                                    },
                                                    onLongPress = { onShowAnimalPicker() }
                                                )
                                            }
                                        ) {
                                            fansirsqi.xposed.sesame.ui.theme.app.EcosystemCardDecorator(modifier = Modifier.graphicsLayer { scaleX = animalScale.value; scaleY = animalScale.value; rotationZ = animalRotation.value; rotationY = animalFlip.value })
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(12.dp))

                                // 时段状态行：当前时段 + 今日节日
                                val timePhaseNow = HolidayTheme.getCurrentTimePhase()
                                val phaseLabel = when (timePhaseNow) {
                                    "dawn" -> "黎明"
                                    "day" -> "白昼"
                                    "sunset" -> "黄昏"
                                    "midnight" -> "深夜"
                                    else -> "日常"
                                }
                                val todayHolidayName = when (HolidayTheme.checkTodayHoliday()) {
                                    "new_year" -> "元旦"
                                    "valentine" -> "情人节"
                                    "labor_day" -> "劳动节"
                                    "mothers_day" -> "母亲节"
                                    "fathers_day" -> "父亲节"
                                    "childrens_day" -> "儿童节"
                                    "national_day" -> "国庆节"
                                    "spring_festival" -> "春节"
                                    "new_years_eve" -> "除夕"
                                    "dragon_boat" -> "端午节"
                                    "qixi" -> "七夕节"
                                    "mid_autumn" -> "中秋节"
                                    "double_ninth" -> "重阳节"
                                    else -> "日常"
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(containerColor.copy(alpha = 0.15f))
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = phaseLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = brandColor
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "今日 $todayHolidayName",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = accentColor.copy(alpha = 0.7f)
                                    )
                                }

                                Spacer(modifier = Modifier.height(12.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val modeDesc = when {
                                        themeMode == "auto" -> {
                                            val today = HolidayTheme.checkTodayHoliday()
                                            val names = mapOf(
                                                "default" to "日常模式", "new_year" to "元旦", "valentine" to "情人节",
                                                "labor_day" to "劳动节", "mothers_day" to "母亲节", "fathers_day" to "父亲节",
                                                "childrens_day" to "儿童节", "national_day" to "国庆节", "spring_festival" to "春节",
                                                "new_years_eve" to "除夕", "dragon_boat" to "端午节", "qixi" to "七夕节",
                                                "mid_autumn" to "中秋节", "double_ninth" to "重阳节"
                                            )
                                            "自动跟随 (${names[today] ?: today})"
                                        }
                                        themeMode == "custom" -> "自定义配色 ($customColor)"
                                        else -> {
                                            val names = mapOf(
                                                "new_year" to "元旦", "valentine" to "情人节", "labor_day" to "劳动节",
                                                "childrens_day" to "儿童节", "dragon_boat" to "端午节", "mid_autumn" to "中秋节",
                                                "spring_festival" to "春节", "national_day" to "国庆节"
                                            )
                                            names[themeMode] ?: themeMode
                                        }
                                    }
                                    
                                    Column {
                                        Text(
                                            text = "当前主题配色：",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = accentColor.copy(alpha = 0.6f)
                                        )
                                        Text(
                                            text = modeDesc,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                            color = brandColor
                                        )
                                    }
                                    
                                    Button(
                                        onClick = { onShowThemeDialog() },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        shape = RoundedCornerShape(8.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = brandColor,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        )
                                    ) {
                                        Icon(
                                            Icons.Rounded.Palette,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.onPrimary
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("切换主题", fontSize = 12.sp, color = MaterialTheme.colorScheme.onPrimary)
                                    }
                                }

                                if (!oneWord.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    HorizontalDivider(color = containerColor.copy(alpha = 0.3f))
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Box(modifier = Modifier.fillMaxWidth().heightIn(min = 36.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = oneWord,
                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Serif),
                                            color = accentColor.copy(alpha = 0.7f),
                                            modifier = Modifier.fillMaxWidth(),
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                            }
}
