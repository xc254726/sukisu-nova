package com.sukisu.nova.ui.screen.license

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sukisu.nova.R
import com.sukisu.nova.data.repository.LicenseRepository
import com.sukisu.nova.data.repository.LicenseState
import com.sukisu.nova.ui.navigation3.LocalNavigator
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Ink = Color(0xFF0A0B0E)
private val InkDim = Color(0xFF9AA0AC)
private val ColdBlue = Color(0xFF8FB8FF)
private val ColdIdle = Color(0xFF5A6070)

private fun timeText(ms: Long): String =
    if (ms <= 0L) "长期" else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(ms))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicenseScreen() {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val repo = remember { LicenseRepository(context) }
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }

    var state by remember { mutableStateOf(repo.load()) }
    var input by remember { mutableStateOf(state.code) }
    var busy by remember { mutableStateOf(false) }

    fun absorb(next: LicenseState, toast: String? = null) {
        state = next
        if (next.code.isNotBlank()) input = next.code
        if (toast != null) scope.launch { snack.showSnackbar(toast) }
    }

    fun submit(activate: Boolean) {
        val code = input.trim()
        if (code.isEmpty()) {
            scope.launch { snack.showSnackbar("先填卡密") }
            return
        }
        scope.launch {
            busy = true
            val next = if (activate) repo.activate(code) else repo.verify(code)
            busy = false
            absorb(next, next.message)
        }
    }

    LaunchedEffect(Unit) {
        if (input.isNotBlank()) {
            val next = repo.verify(input)
            // 自动校对失败时不覆盖界面上的旧记录，只有明确成功或状态码变化才刷新
            if (next.activated || next.code.isNotBlank()) state = next
        }
    }

    val activated = state.activated && !state.expired
    val headline = when {
        !state.reachable -> "连不上服务器"
        activated -> "已授权"
        state.expired -> "卡密已过期"
        state.code.isBlank() -> "未激活"
        else -> "校验未通过"
    }
    val hint = when {
        !state.reachable -> "检查网络或稍后再试，本地记录还在"
        activated -> "到期 ${timeText(state.expireAt)}" + if (state.remainingDays >= 0) " · 还剩 ${state.remainingDays} 天" else ""
        state.expired -> "续费后重新校验即可恢复"
        state.code.isBlank() -> "输入卡密，绑定这台设备"
        else -> state.message.ifBlank { "换一张卡密试试" }
    }

    fun openPay() {
        val link = state.payUrl.ifBlank { "https://sbmh.my/pay?k=" + Uri.encode(input.trim()) }
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun copyDevice() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("device_id", repo.deviceId()))
        scope.launch { snack.showSnackbar("设备号已复制") }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("卡密", fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "凭卡密授权，一台设备一张",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { navigator.pop() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.padding(end = 16.dp).size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(26.dp),
                    colors = CardDefaults.cardColors(containerColor = Ink),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(R.drawable.ic_launcher_chen_face),
                                contentDescription = null,
                                modifier = Modifier.size(58.dp).clip(CircleShape),
                                contentScale = ContentScale.Crop,
                            )
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(if (activated) ColdBlue else ColdIdle),
                                    )
                                    Spacer(Modifier.width(7.dp))
                                    Text(
                                        headline,
                                        fontSize = 19.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.height(5.dp))
                                Text(hint, fontSize = 11.sp, color = InkDim, lineHeight = 15.sp)
                            }
                            if (activated) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(Color.White.copy(alpha = 0.10f))
                                        .padding(horizontal = 9.dp, vertical = 5.dp),
                                ) {
                                    Text("有效", fontSize = 10.sp, color = Color.White.copy(alpha = 0.9f))
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    "设备 " + repo.deviceId().take(12) + "…",
                                    fontSize = 10.sp,
                                    color = InkDim,
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { copyDevice() }) {
                                Text("复制", fontSize = 11.sp, color = ColdBlue)
                            }
                        }
                    }
                }
            }

            item { SectionTitle("卡密") }

            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("卡密") },
                            placeholder = { Text("粘贴卖家给的卡密") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { submit(activate = true) },
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Color.White),
                            ) { Text("激活这台设备", fontSize = 13.sp) }
                            Button(
                                onClick = { submit(activate = false) },
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                ),
                            ) { Text("校验", fontSize = 13.sp) }
                        }
                    }
                }
            }

            item { SectionTitle("授权信息") }

            item { InfoRow("到期时间", timeText(state.expireAt)) }
            item {
                InfoRow(
                    "剩余天数",
                    if (state.remainingDays < 0) "长期" else "${state.remainingDays} 天",
                )
            }
            item { InfoRow("绑定设备", state.device.ifBlank { "还没绑定" }, mono = true) }
            item {
                InfoRow(
                    "上次结果",
                    state.message.ifBlank { "暂无" },
                )
            }

            item { SectionTitle("操作") }

            item {
                ActionRow(
                    icon = Icons.Outlined.Refresh,
                    title = "立即校验",
                    subtitle = "重新向服务器核对一次",
                    onClick = { submit(activate = false) },
                )
            }
            item {
                ActionRow(
                    icon = Icons.Outlined.OpenInNew,
                    title = if (state.expired || state.needPay) "去续费" else "购买 / 续费",
                    subtitle = "打开卖家的卡密页面",
                    onClick = { openPay() },
                )
            }
            item {
                ActionRow(
                    icon = Icons.Outlined.Delete,
                    title = "清除本地记录",
                    subtitle = "只清这台手机上的记录，不影响服务器绑定",
                    tint = MaterialTheme.colorScheme.error,
                    onClick = {
                        repo.clear()
                        state = LicenseState()
                        input = ""
                        scope.launch { snack.showSnackbar("已清除本地记录") }
                    },
                )
            }

            item {
                Text(
                    "卡密只校验授权状态，不会锁住 root、模块这些基础功能。",
                    modifier = Modifier.padding(start = 6.dp, top = 8.dp),
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    lineHeight = 14.sp,
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Row(
        modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String, mono: Boolean = false) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(
                value,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontFamily = if (mono) FontFamily.Monospace else null,
            )
        }
    }
}

@Composable
private fun ActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(17.dp), tint = tint)
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = tint)
                Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
