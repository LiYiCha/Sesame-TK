package fansirsqi.xposed.sesame.ui.components.device

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
internal fun DeviceInfoEcoPage(
    isEcoEnabled: Boolean,
    accentColor: Color,
    brandColor: Color,
    containerColor: Color,
    onShowAnimalPicker: () -> Unit
) {
    val context = LocalContext.current
                            val coroutineScope = rememberCoroutineScope()
                            var ecoAnimType by remember { mutableStateOf(0) }
                            val ecoScale = remember { androidx.compose.animation.core.Animatable(1f) }
                            val ecoRotation = remember { androidx.compose.animation.core.Animatable(0f) }
                            val ecoFlip = remember { androidx.compose.animation.core.Animatable(0f) }

                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(16.dp)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Surface(
                                        color = containerColor,
                                        shape = CircleShape,
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            if (fansirsqi.xposed.sesame.ui.theme.app.EcosystemManager.currentAnimal != null) {
                                                Box(
                                                    modifier = Modifier.pointerInput(Unit) {
                                                        detectTapGestures(
                                                            onTap = { 
                                                                fansirsqi.xposed.sesame.ui.theme.app.EcosystemManager.shuffle()
                                                                if (ecoAnimType == 0) {
                                                                    ecoAnimType = (1..3).random()
                                                                    coroutineScope.launch {
                                                                        when (ecoAnimType) {
                                                                            1 -> { ecoScale.animateTo(0.6f,
                                                                                tween(100)
                                                                            ); ecoScale.animateTo(1.3f, androidx.compose.animation.core.spring(dampingRatio = 0.4f)); ecoScale.animateTo(1f) }
                                                                            2 -> { ecoRotation.animateTo(-30f,
                                                                                tween(50)
                                                                            ); ecoRotation.animateTo(30f,
                                                                                tween(100)
                                                                            ); ecoRotation.animateTo(0f, androidx.compose.animation.core.spring()) }
                                                                            3 -> { ecoFlip.animateTo(360f,
                                                                                tween(500)
                                                                            ); ecoFlip.snapTo(0f) }
                                                                        }
                                                                        ecoAnimType = 0
                                                                    }
                                                                }
                                                            },
                                                            onLongPress = { onShowAnimalPicker() }
                                                        )
                                                    },
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    coil.compose.AsyncImage(
                                                        model = coil.request.ImageRequest.Builder(context)
                                                            .data(fansirsqi.xposed.sesame.ui.theme.app.EcosystemManager.currentAnimal)
                                                            .apply {
                                                                if (fansirsqi.xposed.sesame.ui.theme.app.EcosystemManager.currentAnimal?.endsWith(".svg", ignoreCase = true) == true) {
                                                                    decoderFactory(coil.decode.SvgDecoder.Factory())
                                                                }
                                                            }
                                                            .build(),
                                                        contentDescription = null,
                                                        modifier = Modifier.size(24.dp).graphicsLayer { scaleX = ecoScale.value; scaleY = ecoScale.value; rotationZ = ecoRotation.value; rotationY = ecoFlip.value }
                                                    )
                                                }
                                            } else {
                                                Icon(
                                                    Icons.Rounded.Eco,
                                                    contentDescription = null,
                                                    tint = brandColor,
                                                    modifier = Modifier.size(24.dp).graphicsLayer { scaleX = ecoScale.value; scaleY = ecoScale.value; rotationZ = ecoRotation.value; rotationY = ecoFlip.value }.pointerInput(Unit) {
                                                        detectTapGestures(
                                                            onTap = { 
                                                                fansirsqi.xposed.sesame.ui.theme.app.EcosystemManager.shuffle()
                                                                if (ecoAnimType == 0) {
                                                                    ecoAnimType = (1..3).random()
                                                                    coroutineScope.launch {
                                                                        when (ecoAnimType) {
                                                                            1 -> { ecoScale.animateTo(0.6f,
                                                                                tween(100)
                                                                            ); ecoScale.animateTo(1.3f, androidx.compose.animation.core.spring(dampingRatio = 0.4f)); ecoScale.animateTo(1f) }
                                                                            2 -> { ecoRotation.animateTo(-30f,
                                                                                tween(50)
                                                                            ); ecoRotation.animateTo(30f,
                                                                                tween(100)
                                                                            ); ecoRotation.animateTo(0f, androidx.compose.animation.core.spring()) }
                                                                            3 -> { ecoFlip.animateTo(360f,
                                                                                tween(500)
                                                                            ); ecoFlip.snapTo(0f) }
                                                                        }
                                                                        ecoAnimType = 0
                                                                    }
                                                                }
                                                            },
                                                            onLongPress = { onShowAnimalPicker() }
                                                        )
                                                    }
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            text = "生态守护舱",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = accentColor
                                        )
                                        Text(
                                            text = "大自然的馈赠，生命的气息",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = accentColor.copy(alpha = 0.6f)
                                        )
                                    }
                                    Spacer(modifier = Modifier.weight(1f))
                                    Switch(
                                        checked = isEcoEnabled,
                                        onCheckedChange = { fansirsqi.xposed.sesame.ui.theme.app.EcosystemManager.saveEcoEnabled(it) },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = brandColor,
                                            checkedTrackColor = brandColor.copy(alpha = 0.3f)
                                        ),
                                        modifier = Modifier.scale(0.85f)
                                    )
                                }
                                Spacer(modifier = Modifier.height(16.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(170.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(
                                            brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                                                colors = listOf(
                                                    containerColor.copy(alpha = 0.4f),
                                                    containerColor.copy(alpha = 0.1f)
                                                )
                                            )
                                        )
                                        .pointerInput(Unit) {
                                            detectTapGestures(
                                                onTap = { 
                                                    fansirsqi.xposed.sesame.ui.theme.app.EcosystemManager.shuffle()
                                                    if (ecoAnimType == 0) {
                                                        ecoAnimType = (1..3).random()
                                                        coroutineScope.launch {
                                                            when (ecoAnimType) {
                                                                1 -> { ecoScale.animateTo(0.6f,
                                                                    tween(100)
                                                                ); ecoScale.animateTo(1.3f, androidx.compose.animation.core.spring(dampingRatio = 0.4f)); ecoScale.animateTo(1f) }
                                                                2 -> { ecoRotation.animateTo(-30f,
                                                                    tween(50)
                                                                ); ecoRotation.animateTo(30f,
                                                                    tween(100)
                                                                ); ecoRotation.animateTo(0f, androidx.compose.animation.core.spring()) }
                                                                3 -> { ecoFlip.animateTo(360f,
                                                                    tween(500)
                                                                ); ecoFlip.snapTo(0f) }
                                                            }
                                                            ecoAnimType = 0
                                                        }
                                                    }
                                                },
                                                onLongPress = { onShowAnimalPicker() }
                                            )
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    val infiniteTransition = rememberInfiniteTransition()
                                    val breathScale by infiniteTransition.animateFloat(
                                        initialValue = 0.95f,
                                        targetValue = 1.05f,
                                        animationSpec = infiniteRepeatable(
                                            animation = tween(2000, easing = androidx.compose.animation.core.EaseInOutSine),
                                            repeatMode = RepeatMode.Reverse
                                        )
                                    )
                                    
                                    val finalScale = ecoScale.value * breathScale
                                    
                                    if (fansirsqi.xposed.sesame.ui.theme.app.EcosystemManager.currentAnimal != null) {
                                        coil.compose.AsyncImage(
                                            model = coil.request.ImageRequest.Builder(context)
                                                .data(fansirsqi.xposed.sesame.ui.theme.app.EcosystemManager.currentAnimal)
                                                .apply {
                                                    if (fansirsqi.xposed.sesame.ui.theme.app.EcosystemManager.currentAnimal?.endsWith(".svg", ignoreCase = true) == true) {
                                                        decoderFactory(coil.decode.SvgDecoder.Factory())
                                                    }
                                                }
                                                .build(),
                                            contentDescription = "Ecosystem Centerpiece",
                                            modifier = Modifier.size(80.dp).graphicsLayer { scaleX = finalScale; scaleY = finalScale; rotationZ = ecoRotation.value; rotationY = ecoFlip.value }
                                        )
                                    } else {
                                        Icon(
                                            Icons.Rounded.Eco,
                                            contentDescription = null,
                                            tint = brandColor.copy(alpha = 0.7f),
                                            modifier = Modifier.size(80.dp).graphicsLayer { scaleX = finalScale; scaleY = finalScale; rotationZ = ecoRotation.value; rotationY = ecoFlip.value }
                                        )
                                    }
                                    
                                    Text(
                                        text = "轻触切换 • 长按图鉴",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = accentColor.copy(alpha = 0.4f),
                                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.height(12.dp))

                                // 图鉴统计：动物 / 植物 / 线条
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(containerColor.copy(alpha = 0.25f))
                                        .padding(vertical = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    listOf(
                                        "动物" to fansirsqi.xposed.sesame.ui.theme.app.EcosystemManager.allAnimals.size,
                                        "植物" to fansirsqi.xposed.sesame.ui.theme.app.EcosystemManager.allPlants.size,
                                        "线条" to fansirsqi.xposed.sesame.ui.theme.app.EcosystemManager.allLines.size
                                    ).forEach { (label, count) ->
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(
                                                text = "$count",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = brandColor
                                            )
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = accentColor.copy(alpha = 0.6f)
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(12.dp))

                                // 夜晚星空动画开关（全局深色模式生效）
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(containerColor.copy(alpha = 0.25f))
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "夜晚星空动画",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = accentColor
                                        )
                                        Text(
                                            text = "深色模式下显示全屏星点与新月",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = accentColor.copy(alpha = 0.6f)
                                        )
                                    }
                                    Switch(
                                        checked = fansirsqi.xposed.sesame.ui.theme.app.EcosystemManager.isStarrySkyEnabled,
                                        onCheckedChange = {
                                            fansirsqi.xposed.sesame.ui.theme.app.EcosystemManager.saveStarrySkyEnabled(it)
                                        },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = brandColor,
                                            checkedTrackColor = brandColor.copy(alpha = 0.3f)
                                        ),
                                        modifier = Modifier.scale(0.85f)
                                    )
                                }
                            }
}
