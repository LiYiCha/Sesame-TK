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
internal fun DeviceInfoThemeDialog(
    themeMode: String,
    customColor: String,
    darkMode: String,
    brandColor: Color,
    onThemeModeChange: (String) -> Unit,
    onCustomColorChange: (String) -> Unit,
    onDarkModeChange: (String) -> Unit,
    onDismiss: () -> Unit
) {
            AlertDialog(
                onDismissRequest = onDismiss,
                title = {
                    Column {
                        Text("主题与配色", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        Text("暗黑模式 · 节日主题 · 自定义色彩", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                text = {
                    Column(
                        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // ========== 环形色轮（主体） ==========
                        HolidayWheel(
                            themeMode = themeMode,
                            onSelect = { code ->
                                onThemeModeChange(code)
                                HolidayTheme.saveThemeConfig(code, customColor)
                            }
                        )

                        // ========== 暗黑模式 ==========
                        Text("暗黑模式：", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf(
                                "auto" to "跟随系统",
                                "light" to "浅色",
                                "dark" to "深色"
                            ).forEach { (mode, label) ->
                                val selected = darkMode == mode
                                Surface(
                                    color = if (selected) brandColor else Color.Transparent,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.weight(1f).clickable {
                                        onDarkModeChange(mode)
                                        HolidayTheme.setDarkMode(mode)
                                    }
                                ) {
                                    Text(
                                        text = label,
                                        modifier = Modifier.padding(vertical = 8.dp),
                                        textAlign = TextAlign.Center,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))
                        HorizontalDivider()
                        Spacer(modifier = Modifier.height(4.dp))

                        // ========== 自定义色彩（折叠） ==========
                        var showCustom by remember { mutableStateOf(false) }
                        Surface(
                            color = if (themeMode == "custom") brandColor.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            border = BorderStroke(
                                1.dp,
                                if (themeMode == "custom") brandColor else MaterialTheme.colorScheme.outline
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .padding(horizontal = 12.dp, vertical = 12.dp)
                                    .clickable { showCustom = !showCustom },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(selected = themeMode == "custom", onClick = {
                                    onThemeModeChange("custom")
                                    HolidayTheme.saveThemeConfig("custom", customColor)
                                    showCustom = true
                                })
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("自定义色彩主题", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                Icon(
                                    imageVector = if (showCustom) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        if (showCustom) {
                            Surface(
                                color = if (themeMode == "custom") brandColor.copy(alpha = 0.06f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    // 随机配色按钮
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        Surface(
                                            color = brandColor.copy(alpha = 0.1f),
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier.clickable {
                                                val r = kotlin.random.Random
                                                val randomHex = String.format("#FF%06X", 0xFFFFFF and r.nextInt())
                                                onCustomColorChange(randomHex)
                                                onThemeModeChange("custom")
                                                HolidayTheme.saveThemeConfig("custom", randomHex)
                                            }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Palette,
                                                    contentDescription = "Random Color",
                                                    tint = brandColor,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(Modifier.width(4.dp))
                                                Text("随机配色", fontSize = 12.sp, color = brandColor, fontWeight = FontWeight.Medium)
                                            }
                                        }
                                    }
                                    
                                    Spacer(modifier = Modifier.height(4.dp))
                                    
                                    val presets = listOf(
                                        "#E64000", "#0077B6", "#2C6E49", "#FF758F", 
                                        "#E91E63", "#E65100", "#9C27B0", "#009688"
                                    )
                                    val chunkedPresets = presets.chunked(4)
                                    chunkedPresets.forEach { rowPresets ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            rowPresets.forEach { hex ->
                                                val isCurrentColor = customColor.lowercase() == hex.lowercase()
                                                Box(
                                                    modifier = Modifier
                                                        .size(32.dp)
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(Color(android.graphics.Color.parseColor(hex)))
                                                        .clickable {
                                                            onThemeModeChange("custom")
                                                            onCustomColorChange(hex)
                                                            HolidayTheme.saveThemeConfig("custom", hex)
                                                        }
                                                        .let {
                                                            if (isCurrentColor && themeMode == "custom") {
                                                                it.border(2.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(6.dp))
                                                            } else {
                                                                it
                                                            }
                                                        }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = onDismiss) {
                        Text("完成")
                    }
                }
            )
}
