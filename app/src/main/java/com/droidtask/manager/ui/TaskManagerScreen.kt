package com.droidtask.manager.ui

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.droidtask.manager.data.NetworkConnectionInfo
import com.droidtask.manager.data.ProcessInfo
import com.droidtask.manager.data.SystemMetrics
import com.droidtask.manager.shizuku.ShizukuState
import com.droidtask.manager.termux.TermuxBridge

private val WinDarkBg = Color(0xFF191919)
private val WinCardBg = Color(0xFF242424)
private val WinAccent = Color(0xFF4CC2FF)
private val WinGreen = Color(0xFF6CCB5F)
private val WinOrange = Color(0xFFFCE100)
private val WinRed = Color(0xFFFF6B6B)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskManagerScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val shizukuState by viewModel.shizukuState.collectAsState()
    val metrics by viewModel.metrics.collectAsState()
    val cpuHistory by viewModel.cpuHistory.collectAsState()
    val ramHistory by viewModel.ramHistory.collectAsState()
    val processes by viewModel.processes.collectAsState()
    val connections by viewModel.connections.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val sortBy by viewModel.sortBy.collectAsState()
    val toastMsg by viewModel.toastMessage.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedProcess by remember { mutableStateOf<ProcessInfo?>(null) }

    LaunchedEffect(toastMsg) {
        toastMsg?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.clearToast()
        }
    }

    Scaffold(
        containerColor = WinDarkBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF202020),
                    titleContentColor = Color.White
                ),
                title = {
                    Column {
                        Text("Droid Task Manager", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(
                            text = if (shizukuState.isServiceConnected)
                                "Shizuku متصل (UID: ${shizukuState.uid})"
                            else
                                "Shizuku غير متصل",
                            color = if (shizukuState.isServiceConnected) WinGreen else WinRed,
                            fontSize = 12.sp
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.refreshNow() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "تحديث", tint = Color.White)
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF202020)) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.List, null) },
                    label = { Text("العمليات") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Speed, null) },
                    label = { Text("الأداء") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.NetworkCheck, null) },
                    label = { Text("الشبكة") }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.Terminal, null) },
                    label = { Text("Termux") }
                )
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (selectedTab) {
                0 -> ProcessesTab(
                    shizukuState = shizukuState,
                    processes = processes,
                    searchQuery = searchQuery,
                    sortBy = sortBy,
                    onSearchChange = viewModel::setSearchQuery,
                    onSortChange = viewModel::setSortBy,
                    onRequestShizuku = { viewModel.shizuku.requestPermission() },
                    onProcessClick = { selectedProcess = it }
                )
                1 -> PerformanceTab(metrics, cpuHistory, ramHistory)
                2 -> NetworkTab(shizukuState, metrics, connections) {
                    viewModel.shizuku.requestPermission()
                }
                3 -> TermuxTab(
                    onRunCommand = { cmd, bg -> viewModel.runInTermux(cmd, bg) }
                )
            }
        }
    }

    selectedProcess?.let { proc ->
        AlertDialog(
            onDismissRequest = { selectedProcess = null },
            containerColor = WinCardBg,
            titleContentColor = Color.White,
            textContentColor = Color.LightGray,
            title = { Text(proc.appLabel ?: proc.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("PID: ${proc.pid} | User: ${proc.user}")
                    Text("الحزمة: ${proc.name}")
                    Text("CPU: ${"%.1f".format(proc.cpuPercent)}% | RAM: ${"%.1f".format(proc.ramMb)} MB")
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = WinRed),
                    onClick = {
                        viewModel.endTask(proc)
                        selectedProcess = null
                    }
                ) {
                    Text("إنهاء المهمة (Kill)")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (proc.name.contains(".")) {
                        TextButton(onClick = {
                            viewModel.forceStopApp(proc)
                            selectedProcess = null
                        }) {
                            Text("Force Stop", color = WinOrange)
                        }
                    }
                    TextButton(onClick = {
                        viewModel.runInTermux(
                            "ps -p ${proc.pid} -o pid,ppid,user,%cpu,%mem,rss,stat,args; echo '---'; read -p 'اضغط Enter للإغلاق...'"
                        )
                        selectedProcess = null
                    }) {
                        Text("فحص في Termux", color = WinAccent)
                    }
                }
            }
        )
    }
}

@Composable
fun ShizukuBanner(state: ShizukuState, onRequest: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF332222)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = if (!state.isBinderAlive)
                    "خدمة Shizuku غير شغالة! افتح تطبيق Shizuku وشغّله عبر التصحيح اللاسلكي."
                else
                    "التطبيق يحتاج صلاحية Shizuku لعرض كل العمليات وإنهائها.",
                color = Color.White,
                fontSize = 14.sp
            )
            if (state.isBinderAlive && !state.hasPermission) {
                Button(onClick = onRequest) {
                    Text("منح صلاحية Shizuku")
                }
            }
        }
    }
}

@Composable
fun ProcessesTab(
    shizukuState: ShizukuState,
    processes: List<ProcessInfo>,
    searchQuery: String,
    sortBy: SortBy,
    onSearchChange: (String) -> Unit,
    onSortChange: (SortBy) -> Unit,
    onRequestShizuku: () -> Unit,
    onProcessClick: (ProcessInfo) -> Unit
) {
    val filtered = remember(processes, searchQuery, sortBy) {
        processes.filter {
            searchQuery.isBlank() ||
                it.name.contains(searchQuery, ignoreCase = true) ||
                (it.appLabel?.contains(searchQuery, ignoreCase = true) == true) ||
                it.pid.toString().contains(searchQuery)
        }.let { list ->
            when (sortBy) {
                SortBy.CPU -> list.sortedByDescending { it.cpuPercent }
                SortBy.RAM -> list.sortedByDescending { it.ramMb }
                SortBy.NAME -> list.sortedBy { it.appLabel ?: it.name }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (!shizukuState.isServiceConnected) {
            ShizukuBanner(shizukuState, onRequestShizuku)
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("ابحث بالاسم أو PID...") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(selected = sortBy == SortBy.CPU, onClick = { onSortChange(SortBy.CPU) }, label = { Text("CPU %") })
            FilterChip(selected = sortBy == SortBy.RAM, onClick = { onSortChange(SortBy.RAM) }, label = { Text("RAM MB") })
            FilterChip(selected = sortBy == SortBy.NAME, onClick = { onSortChange(SortBy.NAME) }, label = { Text("الاسم") })
            Spacer(Modifier.weight(1f))
            Text("${filtered.size} عملية", color = Color.Gray, modifier = Modifier.align(Alignment.CenterVertically))
        }

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(filtered, key = { it.pid }) { proc ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onProcessClick(proc) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = proc.appLabel ?: proc.name,
                            color = Color.White,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "PID ${proc.pid} • ${proc.user} • ${proc.state}",
                            color = Color.Gray,
                            fontSize = 12.sp
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "${"%.1f".format(proc.cpuPercent)}%",
                            color = if (proc.cpuPercent > 20f) WinRed else WinAccent,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${"%.1f".format(proc.ramMb)} MB",
                            color = WinGreen,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        )
                    }
                }
                HorizontalDivider(color = Color(0xFF2C2C2C))
            }
        }
    }
}

@Composable
fun PerformanceTab(
    metrics: SystemMetrics,
    cpuHistory: List<Float>,
    ramHistory: List<Float>
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            MetricGraphCard(
                title = "المعالج (CPU)",
                subtitle = "${"%.1f".format(metrics.cpuUsagePercent)}% • ${metrics.cpuCores} أنوية",
                values = cpuHistory,
                lineColor = WinAccent
            )
        }
        item {
            val ramPct = if (metrics.totalRamMb > 0) (metrics.usedRamMb * 100f / metrics.totalRamMb) else 0f
            MetricGraphCard(
                title = "الذاكرة (RAM)",
                subtitle = "${metrics.usedRamMb} / ${metrics.totalRamMb} MB (${"%.1f".format(ramPct)}%)",
                values = ramHistory,
                lineColor = WinGreen
            )
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = WinCardBg), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("تفاصيل الأنوية والبطارية", color = Color.White, fontWeight = FontWeight.Bold)
                    Text(
                        text = "البطارية: ${metrics.batteryPercent}% • الحرارة: ${metrics.batteryTempC}°C",
                        color = WinOrange,
                        fontSize = 13.sp
                    )
                    Text(
                        text = "ترددات الأنوية (MHz): " + metrics.coreFreqsMhz.joinToString(" | "),
                        color = Color.LightGray,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
fun MetricGraphCard(
    title: String,
    subtitle: String,
    values: List<Float>,
    lineColor: Color
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = WinCardBg),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(subtitle, color = lineColor, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
            }
            Spacer(Modifier.height(10.dp))
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .background(Color(0xFF151515), RoundedCornerShape(6.dp))
            ) {
                val stepX = size.width / (values.size - 1).coerceAtLeast(1)
                val gridColor = Color(0xFF282828)
                for (i in 1..3) {
                    val y = size.height * (i / 4f)
                    drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                }
                val path = Path()
                values.forEachIndexed { idx, v ->
                    val x = idx * stepX
                    val y = size.height - (v.coerceIn(0f, 100f) / 100f) * size.height
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path = path, color = lineColor, style = Stroke(width = 3f))
            }
        }
    }
}

@Composable
fun NetworkTab(
    shizukuState: ShizukuState,
    metrics: SystemMetrics,
    connections: List<NetworkConnectionInfo>,
    onRequestShizuku: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = WinCardBg), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("حالة الشبكة الحية", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("النوع: ${metrics.networkType} | IP: ${metrics.localIp}", color = WinAccent)
                    Text(
                        "التنزيل: ${"%.1f".format(metrics.rxSpeedKbps)} KB/s  |  الرفع: ${"%.1f".format(metrics.txSpeedKbps)} KB/s",
                        color = WinGreen,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        if (!shizukuState.isServiceConnected) {
            item { ShizukuBanner(shizukuState, onRequestShizuku) }
        } else {
            item {
                Text(
                    "الاتصالات والمنافذ النشطة (${connections.size})",
                    color = Color.LightGray,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            items(connections) { conn ->
                Card(colors = CardDefaults.cardColors(containerColor = WinCardBg), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            "${conn.protocol} • ${conn.state}",
                            color = WinAccent,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        Text(
                            "${conn.localAddress}  ➜  ${conn.remoteAddress}",
                            color = Color.White,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        )
                        Text(conn.processOrUid, color = Color.Gray, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
fun TermuxTab(onRunCommand: (String, Boolean) -> Unit) {
    val context = LocalContext.current
    val installed = remember { TermuxBridge.isTermuxInstalled(context) }
    var hasPerm by remember { mutableStateOf(TermuxBridge.hasRunCommandPermission(context)) }
    var customCmd by remember { mutableStateOf("watch -n 1 ss -tunap") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = WinCardBg), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("ربط Termux", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(
                        text = "Termux: ${if (installed) "مثبت" else "غير مثبت"} • الصلاحية: ${if (hasPerm) "ممنوحة" else "مطلوبة"}",
                        color = if (installed && hasPerm) WinGreen else WinOrange
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            TermuxBridge.openAppPermissionsSettings(context)
                        }) {
                            Text("فتح إعدادات الصلاحيات")
                        }
                        OutlinedButton(onClick = {
                            hasPerm = TermuxBridge.hasRunCommandPermission(context)
                        }) {
                            Text("تحقق")
                        }
                    }
                    Text(
                        "ملاحظة: يجب تفعيل allow-external-apps = true في ~/.termux/termux.properties داخل Termux.",
                        color = Color.Gray,
                        fontSize = 12.sp
                    )
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = WinCardBg), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("أدوات المراقبة السريعة", color = Color.White, fontWeight = FontWeight.Bold)
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onRunCommand("command -v htop >/dev/null || pkg install -y htop; htop", false) }
                    ) {
                        Text("تشغيل htop (مراقب العمليات الكامل)")
                    }
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onRunCommand("command -v btop >/dev/null || pkg install -y btop; btop", false) }
                    ) {
                        Text("تشغيل btop (واجهة رسومية في الطرفية)")
                    }
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onRunCommand("watch -n 1 'ip -4 addr; echo ---; ss -tunap'", false) }
                    ) {
                        Text("مراقبة الشبكة والمنافذ لحظياً في Termux")
                    }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = WinCardBg), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("أمر مخصص إلى Termux", color = Color.White, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = customCmd,
                        onValueChange = { customCmd = it },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(onClick = { onRunCommand(customCmd, false) }) {
                        Text("تنفيذ في Termux")
                    }
                }
            }
        }
    }
}
