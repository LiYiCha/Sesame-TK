package fansirsqi.xposed.sesame.ui.components.device

import android.os.Build
import fansirsqi.xposed.sesame.data.ViewAppInfo
import fansirsqi.xposed.sesame.util.XpFrameworkDetector
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.saveable.rememberSaveable
import fansirsqi.xposed.sesame.ui.theme.app.HolidayTheme
import fansirsqi.xposed.sesame.ui.BaseActivity
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fansirsqi.xposed.sesame.BuildConfig
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.roundToInt

// ============ 主题配置 · 环形色轮（方案 D） ============
@Composable
internal fun HolidayWheel(
    themeMode: String,
    onSelect: (String) -> Unit
) {
    val holidays = listOf(
        "new_year" to "元旦", "valentine" to "情人节", "labor_day" to "劳动节",
        "mothers_day" to "母亲节", "fathers_day" to "父亲节", "childrens_day" to "儿童节",
        "national_day" to "国庆节", "spring_festival" to "春节", "new_years_eve" to "除夕",
        "dragon_boat" to "端午节", "qixi" to "七夕节", "mid_autumn" to "中秋节",
        "double_ninth" to "重阳节", "default" to "默认"
    )
    val angleStep = 360f / holidays.size
    val todayCode = HolidayTheme.checkTodayHoliday()
    val isAuto = themeMode == "auto"
    val derivedIndex = remember(themeMode, todayCode) {
        holidays.indexOfFirst { it.first == themeMode }
            .let { idx -> if (idx >= 0) idx else holidays.indexOfFirst { it.first == todayCode }.let { if (it >= 0) it else 0 } }
    }
    var targetRotation by remember { mutableFloatStateOf(-derivedIndex * angleStep) }
    LaunchedEffect(derivedIndex) { targetRotation = -derivedIndex * angleStep }
    val wheelRotation by animateFloatAsState(
        targetValue = targetRotation,
        animationSpec = tween(durationMillis = 280),
        label = "wheelRotation"
    )

    val density = LocalDensity.current
    val wheelDiameter = 288.dp
    val radiusPx = with(density) { 112.dp.toPx() }

    val defaultTheme = HolidayTheme.HOLIDAY_THEMES["default"]!!
    val currentTheme = HolidayTheme.HOLIDAY_THEMES[holidays[derivedIndex].first] ?: defaultTheme
    val todayTheme = HolidayTheme.HOLIDAY_THEMES[todayCode] ?: defaultTheme
    val cardTheme = if (isAuto) todayTheme else currentTheme

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(wheelDiameter + 8.dp)
            .pointerInput(holidays.size) {
                var lastAngle = 0f
                fun angleOf(pos: Offset): Float {
                    val c = size.width / 2f
                    val a = atan2(pos.y - c, pos.x - c)
                    return (a * 180f / PI).toFloat()
                }
                detectDragGestures(
                    onDragStart = { lastAngle = angleOf(it) },
                    onDrag = { change, _ ->
                        change.consume()
                        val a = angleOf(change.position)
                        var delta = a - lastAngle
                        if (delta > 180f) delta -= 360f
                        if (delta < -180f) delta += 360f
                        lastAngle = a
                        targetRotation += delta
                    },
                    onDragEnd = {
                        val idx = ((-targetRotation / angleStep).roundToInt()).mod(holidays.size)
                        onSelect(holidays[idx].first)
                    },
                    onDragCancel = {
                        val idx = ((-targetRotation / angleStep).roundToInt()).mod(holidays.size)
                        onSelect(holidays[idx].first)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        // 旋转层：色点
        Box(
            modifier = Modifier
                .size(wheelDiameter)
                .graphicsLayer { rotationZ = wheelRotation },
            contentAlignment = Alignment.Center
        ) {
            holidays.forEachIndexed { i, (code, label) ->
                val rad = (i * angleStep - 90f) * (PI / 180f)
                val xPx = (radiusPx * cos(rad)).roundToInt()
                val yPx = (radiusPx * sin(rad)).roundToInt()
                val tc = HolidayTheme.HOLIDAY_THEMES[code] ?: defaultTheme
                val isSelected = i == derivedIndex && !isAuto
                val dotSize by animateDpAsState(
                    targetValue = if (isSelected) 34.dp else 24.dp,
                    animationSpec = tween(durationMillis = 200),
                    label = "dotSize"
                )
                // 取节日名首字作为色点标识
                val dotChar = label.first().toString()
                val dotTextColor = if (HolidayTheme.isColorLight(tc.mainColor)) Color(0xFF1A1A1A) else Color.White
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset { IntOffset(xPx, yPx) }
                        .size(dotSize)
                        .clip(CircleShape)
                        .background(tc.mainColor)
                        .border(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                            shape = CircleShape
                        )
                        .clickable {
                            onSelect(code)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = dotChar,
                        fontSize = if (isSelected) 13.sp else 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = dotTextColor
                    )
                }
            }
        }

        // 中心色卡（不随轮盘旋转）
        Surface(
            color = cardTheme.cardBgColor,
            border = BorderStroke(1.dp, cardTheme.mainColor.copy(alpha = 0.35f)),
            shape = RoundedCornerShape(22.dp),
            shadowElevation = 3.dp,
            modifier = Modifier
                .width(160.dp)
                .height(140.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Top
            ) {
                if (isAuto) {
                    Icon(
                        Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = cardTheme.mainColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "自动 · 今日${cardTheme.title}",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = cardTheme.textColor,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "拖动或点击色点切换",
                        fontSize = 10.sp,
                        color = cardTheme.textColor.copy(alpha = 0.6f),
                        textAlign = TextAlign.Center
                    )
                } else {
                    Text(
                        cardTheme.title,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = cardTheme.textColor,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        cardTheme.story,
                        fontSize = 11.sp,
                        color = cardTheme.textColor.copy(alpha = 0.75f),
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(6.dp))
                Surface(
                    color = if (isAuto) cardTheme.mainColor.copy(alpha = 0.5f) else cardTheme.mainColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.clickable {
                        onSelect("auto")
                    }
                ) {
                    Text(
                        if (isAuto) "自动跟随中" else "设为自动",
                        fontSize = 10.sp,
                        // isAuto 时背景为主色 50% 透明，浅色主色（粉/蓝/橙/金）需用深色文字保证对比度
                        color = if (isAuto) {
                            if (HolidayTheme.isColorLight(cardTheme.mainColor)) Color(0xFF1A1A1A) else Color.White
                        } else cardTheme.mainColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun DeviceInfoRow(label: String, value: String, accentColor: Color) {
    var showFull by remember { mutableStateOf(false) }
    
    val isSensitive = label == "Verify ID"
    val displayValue = if (isSensitive && !showFull) "••••••••••••" else value
    
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .let { 
                if (isSensitive) it.clickable { showFull = !showFull } else it
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(accentColor.copy(alpha = 0.4f))
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = accentColor.copy(alpha = 0.6f),
            modifier = Modifier.width(100.dp)
        )
        Text(
            text = displayValue,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = accentColor.copy(alpha = 0.9f),
            modifier = Modifier.weight(1f)
        )
        
        if (isSensitive) {
            Icon(
                if (showFull) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = accentColor.copy(alpha = 0.5f)
            )
        }
    }
}

