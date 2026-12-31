package com.droidtask.manager.data

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.BatteryManager
import com.droidtask.manager.shizuku.ShizukuManager
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

data class ProcessInfo(
    val pid: Int,
    val user: String,
    val cpuPercent: Float,
    val ramMb: Float,
    val state: String,
    val name: String,
    val appLabel: String?
)

data class NetworkConnectionInfo(
    val protocol: String,
    val state: String,
    val localAddress: String,
    val remoteAddress: String,
    val processOrUid: String
)

data class SystemMetrics(
    val cpuUsagePercent: Float = 0f,
    val cpuCores: Int = Runtime.getRuntime().availableProcessors(),
    val coreFreqsMhz: List<Int> = emptyList(),
    val totalRamMb: Long = 0L,
    val usedRamMb: Long = 0L,
    val availableRamMb: Long = 0L,
    val rxSpeedKbps: Float = 0f,
    val txSpeedKbps: Float = 0f,
    val localIp: String = "غير متصل",
    val networkType: String = "غير متصل",
    val batteryTempC: Float = 0f,
    val batteryPercent: Int = 0
)

class SystemMonitor(
    private val context: Context,
    private val shizuku: ShizukuManager
) {
    private var prevIdle = 0L
    private var prevTotal = 0L
    private var prevRxBytes = TrafficStats.getTotalRxBytes()
    private var prevTxBytes = TrafficStats.getTotalTxBytes()
    private var prevTimeMs = System.currentTimeMillis()

    fun readSystemMetrics(): SystemMetrics {
        val cpuPct = readCpuUsagePercent()
        val freqs = readCoreFreqs()
        val (totalRam, availRam) = readMemoryInfo()
        val usedRam = (totalRam - availRam).coerceAtLeast(0L)

        val now = System.currentTimeMillis()
        val dtSec = ((now - prevTimeMs).coerceAtLeast(200L)) / 1000f
        val curRx = TrafficStats.getTotalRxBytes()
        val curTx = TrafficStats.getTotalTxBytes()
        val rxKbps = if (curRx >= 0 && prevRxBytes >= 0) ((curRx - prevRxBytes) / 1024f) / dtSec else 0f
        val txKbps = if (curTx >= 0 && prevTxBytes >= 0) ((curTx - prevTxBytes) / 1024f) / dtSec else 0f
        prevRxBytes = curRx
        prevTxBytes = curTx
        prevTimeMs = now

        val (batPct, batTemp) = readBattery()
        val (netType, ip) = readNetworkSummary()

        return SystemMetrics(
            cpuUsagePercent = cpuPct,
            cpuCores = Runtime.getRuntime().availableProcessors(),
            coreFreqsMhz = freqs,
            totalRamMb = totalRam,
            usedRamMb = usedRam,
            availableRamMb = availRam,
            rxSpeedKbps = rxKbps.coerceAtLeast(0f),
            txSpeedKbps = txKbps.coerceAtLeast(0f),
            localIp = ip,
            networkType = netType,
            batteryTempC = batTemp,
            batteryPercent = batPct
        )
    }

    private fun readCpuUsagePercent(): Float {
        return try {
            val line = File("/proc/stat").bufferedReader().use { it.readLine() } ?: return 0f
            val parts = line.trim().split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
            if (parts.size < 4) return 0f
            val idle = parts[3] + parts.getOrElse(4) { 0L }
            val total = parts.sum()
            val diffIdle = idle - prevIdle
            val diffTotal = total - prevTotal
            prevIdle = idle
            prevTotal = total
            if (diffTotal <= 0L) 0f else ((diffTotal - diffIdle) * 100f / diffTotal).coerceIn(0f, 100f)
        } catch (_: Exception) {
            0f
        }
    }

    private fun readCoreFreqs(): List<Int> {
        val count = Runtime.getRuntime().availableProcessors()
        return (0 until count).map { idx ->
            runCatching {
                val khz = File("/sys/devices/system/cpu/cpu$idx/cpufreq/scaling_cur_freq")
                    .readText().trim().toInt()
                khz / 1000
            }.getOrDefault(0)
        }
    }

    private fun readMemoryInfo(): Pair<Long, Long> {
        var totalKb = 0L
        var availKb = 0L
        runCatching {
            File("/proc/meminfo").forEachLine { line ->
                when {
                    line.startsWith("MemTotal:") -> totalKb = extractKb(line)
                    line.startsWith("MemAvailable:") -> availKb = extractKb(line)
                }
            }
        }
        return (totalKb / 1024L) to (availKb / 1024L)
    }

    private fun extractKb(line: String): Long {
        return Regex("(\\d+)").find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
    }

    private fun readBattery(): Pair<Int, Float> {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val temp = (intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else 0
        return pct to temp
    }

    private fun readNetworkSummary(): Pair<String, String> {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork
        val caps = cm.getNetworkCapabilities(net)
        val type = when {
            caps == null -> "غير متصل"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "متصل"
        }

        val ip = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { !it.isLoopbackAddress && it is Inet4Address }
                ?.hostAddress
        }.getOrNull() ?: "127.0.0.1"

        return type to ip
    }

    suspend fun fetchProcesses(): List<ProcessInfo> {
        if (!shizuku.state.value.isServiceConnected) return emptyList()

        val topOut = shizuku.exec("top -b -n 1 -m 80 -q 2>/dev/null")
        val parsedTop = parseTopOutput(topOut)
        if (parsedTop.isNotEmpty()) return parsedTop

        val psOut = shizuku.exec("ps -A -o PID,USER,RSS,S,NAME 2>/dev/null || ps -A")
        return parsePsOutput(psOut)
    }

    private fun parseTopOutput(output: String): List<ProcessInfo> {
        val pm = context.packageManager
        val results = mutableListOf<ProcessInfo>()
        for (raw in output.lines()) {
            val line = raw.trim()
            if (line.isEmpty() || !line[0].isDigit()) continue
            val cols = line.split(Regex("\\s+"))
            if (cols.size < 12) continue
            val pid = cols[0].toIntOrNull() ?: continue
            val user = cols[1]
            val resMb = parseMemToMb(cols[5])
            val state = cols[7]
            val cpu = cols[8].toFloatOrNull() ?: 0f
            val name = cols.drop(11).joinToString(" ").substringBefore(" ")
            val label = resolveAppLabel(pm, name)
            results.add(ProcessInfo(pid, user, cpu, resMb, state, name, label))
        }
        return results
    }

    private fun parsePsOutput(output: String): List<ProcessInfo> {
        val pm = context.packageManager
        val results = mutableListOf<ProcessInfo>()
        for (raw in output.lines().drop(1)) {
            val cols = raw.trim().split(Regex("\\s+"))
            if (cols.size < 5) continue
            val pid = cols[0].toIntOrNull() ?: continue
            val user = cols[1]
            val rssKb = cols[2].toFloatOrNull() ?: 0f
            val state = cols[3]
            val name = cols.drop(4).joinToString(" ")
            results.add(
                ProcessInfo(
                    pid = pid,
                    user = user,
                    cpuPercent = 0f,
                    ramMb = rssKb / 1024f,
                    state = state,
                    name = name,
                    appLabel = resolveAppLabel(pm, name)
                )
            )
        }
        return results
    }

    private fun parseMemToMb(token: String): Float {
        val clean = token.uppercase()
        val num = clean.filter { it.isDigit() || it == '.' }.toFloatOrNull() ?: return 0f
        return when {
            clean.endsWith("G") -> num * 1024f
            clean.endsWith("M") -> num
            clean.endsWith("K") -> num / 1024f
            else -> num / (1024f * 1024f)
        }
    }

    private fun resolveAppLabel(pm: PackageManagerCompatAlias, processName: String): String? {
        val pkg = processName.substringBefore(":")
        if (!pkg.contains(".")) return null
        return runCatching {
            val appInfo = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(appInfo).toString()
        }.getOrNull()
    }

    suspend fun killProcess(pid: Int): String {
        return shizuku.exec("kill -9 $pid")
    }

    suspend fun forceStopApp(packageName: String): String {
        val cleanPkg = packageName.substringBefore(":").replace(Regex("[^a-zA-Z0-9._]"), "")
        return shizuku.exec("am force-stop $cleanPkg")
    }

    suspend fun fetchNetworkConnections(): List<NetworkConnectionInfo> {
        if (!shizuku.state.value.isServiceConnected) return emptyList()
        val ssOut = shizuku.exec("ss -tunap 2>/dev/null || netstat -tunap 2>/dev/null")
        val list = mutableListOf<NetworkConnectionInfo>()
        for (raw in ssOut.lines()) {
            val line = raw.trim()
            if (line.startsWith("tcp", true) || line.startsWith("udp", true)) {
                val cols = line.split(Regex("\\s+"))
                if (cols.size >= 6) {
                    val proto = cols[0].uppercase()
                    val state = cols[1]
                    val local = cols[4]
                    val remote = cols[5]
                    val proc = cols.drop(6).joinToString(" ").ifBlank { "system" }
                    list.add(NetworkConnectionInfo(proto, state, local, remote, proc))
                }
            }
        }
        return list
    }
}

private typealias PackageManagerCompatAlias = android.content.pm.PackageManager
