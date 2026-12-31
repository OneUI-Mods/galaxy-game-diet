package net.ryuya_dev.galaxygamediet

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DeviceMetricsTest {
    @get:Rule val folder = TemporaryFolder()

    private fun node(path: String, value: String): File =
        folder.root.resolve(path.removePrefix("/")).apply {
            checkNotNull(parentFile).mkdirs()
            writeText(value)
        }

    private fun zone(index: Int, type: String, temp: String?): String {
        val path = "/sys/class/thermal/thermal_zone$index"
        node("$path/type", "$type\n")
        if (temp != null) node("$path/temp", temp)
        return path
    }

    private fun String.localPaths() =
        replace(Regex("""(?<![\w/])/(sys|proc|data|dev(?!/null))\b"""), "./$1")

    // 権限確認と参照先だけを置き換え、実際のシェルでノードの選択とキャッシュを検証する。
    private fun scan(vararg cached: String): String {
        val script = GameDietRepository().snapshotScript(cached.toList()).localPaths()
        val process = ProcessBuilder("/bin/sh", "-c", "id() { echo 0; }\n$script")
            .directory(folder.root).start()
        val result = RootShell.collect(process, 5_000L)
        assertTrue(result.stderr, result.isSuccess)
        assertEquals("", result.stderr)
        return result.stdout.replace("ZONE=./sys/", "ZONE=/sys/")
    }

    @Test
    fun readAhead_usesModuleSelectionWhenInstalled() {
        node("/sys/block/mmcblk0/queue/read_ahead_kb", "256")
        assertEquals(256, GameDietRepository.parseSnapshotOutput(scan()).liveReadAheadKb)

        val common = listOf(File("../module/common.sh"), File("module/common.sh")).first { it.isFile }
        node("${GameDietRepository.MOD_DIR}/common.sh", common.readText().localPaths())
        node("/sys/block/sda/queue/read_ahead_kb", "512")
        node("/sys/block/sda/removable", "0")
        node("/sys/block/mmcblk0/removable", "0")
        node("/sys/block/mmcblk0/mmcblk0p12/partition", "12")
        val partition = node("/dev/block/mmcblk0p12", "")
        val link = partition.resolveSibling("by-name").apply { mkdir() }.resolve("userdata")
        Files.createSymbolicLink(link.toPath(), partition.toPath())
        assertEquals(256, GameDietRepository.parseSnapshotOutput(scan()).liveReadAheadKb)
        node("/sys/block/mmcblk0/removable", "1")
        assertEquals(-1, GameDietRepository.parseSnapshotOutput(scan()).liveReadAheadKb)
    }

    @Test
    fun gpuClock_selectsFirstReadableNodeAndDisplaysMHz() {
        val clocks = listOf(
            Triple("/sys/class/kgsl/kgsl-3d0/gpuclk", "1000000000", "1000 MHz"),
            Triple("/sys/class/kgsl/kgsl-3d0/clock_mhz", "950", "950 MHz"),
            Triple("/sys/kernel/gpu/gpu_clock", "858000", "858 MHz"),
            Triple("/sys/class/misc/mali0/device/clock", "800", "800 MHz"),
            Triple("/sys/class/devfreq/26000000.sgpu/cur_freq", "751000000", "751 MHz"),
            Triple("/sys/class/devfreq/13000000.mali/cur_freq", "614400", "614.4 MHz"),
            Triple("/sys/class/devfreq/10000000.gpu/cur_freq", "550000000", "550 MHz"),
        )
        node("/sys/class/devfreq/10000000.cpu/cur_freq", "2200000000")
        for ((path, raw) in clocks) node(path, "$raw\n")
        for ((path, raw, expected) in clocks) {
            val output = scan()
            assertEquals(path, listOf("GPU_CLK=$raw"), output.lines().filter { it.startsWith("GPU_CLK=") })
            val snapshot = GameDietRepository.parseSnapshotOutput(output)
            assertEquals(path, expected, snapshot.gpuClockHz?.let(::formatGpuClock))
            assertTrue(folder.root.resolve(path.drop(1)).delete())
        }
        assertNull(GameDietRepository.parseSnapshotOutput(scan()).gpuClockHz)
    }

    @Test
    fun gpuClock_skipsBrokenReadingsButKeepsIdleZero() {
        node("/sys/class/kgsl/kgsl-3d0/gpuclk", "")
        node("/sys/class/kgsl/kgsl-3d0/clock_mhz", "N/A")
        node("/sys/kernel/gpu/gpu_clock", "  0  ")
        node("/sys/class/devfreq/mali0/cur_freq", "700000")
        assertEquals(0L, GameDietRepository.parseSnapshotOutput(scan()).gpuClockHz)
    }

    @Test
    fun gpuClock_convertsBoundsWithoutOverflowOrTruncation() {
        fun parse(raw: String) = GameDietRepository.parseSnapshotOutput("GPU_CLK=$raw").gpuClockHz
        for ((raw, hz) in listOf(
            "1" to 1_000_000L, "5000" to 5_000_000_000L,
            "10000" to 10_000_000L, "5000000" to 5_000_000_000L,
            "10000000" to 10_000_000L, "5000000000" to 5_000_000_000L,
        )) assertEquals(raw, hz, parse(raw))
        for (raw in listOf("-1", "5001", "5000001", "5000000001", "9223372036854775808")) {
            assertNull(raw, parse(raw))
        }
        assertEquals("614.400001 MHz", formatGpuClock(614_400_001L))
    }

    @Test
    fun thermalZones_classifyQualcommExynosAndMediaTekByType() {
        val gpuTypes = listOf("gpu", "GPU-0-0", "G3D", "g3d-1", "sGpu0", "Mali-G78", "mtktsgpu")
        val cpuTypes = listOf(
            "cpu-0-4-1", "cpu-1-0-0", "cpullc-0-0", "BIG", "mid", "MID0", "Mid1", "LITTLE",
            "prime", "cpu", "Cpu0-thermal", "cpu_big0", "CPU_LITTLE", "cpuss-0", "mtktscpu",
        )
        val ignored = listOf(
            "battery", "charger", "skin", "soc_thermal", "gpu-skin", "GPU_BATTERY", "cpu-charger",
            "mtktsbattery", "gpu-pmic", "cpu_usb", "midframe", "big_battery", "little-skin", "npu",
        )
        val types = gpuTypes + cpuTypes + ignored
        val paths = types.mapIndexed { index, type -> zone(index, type, (30_000 + index).toString()) }
        val lines = scan().lines()
        types.forEachIndexed { index, type ->
            val value = 30_000 + index
            assertEquals(type, type in gpuTypes, "GPU_TEMP=$value" in lines)
            assertEquals(type, type in cpuTypes, "CPU_TEMP=$value" in lines)
            assertEquals(type, type !in ignored, "ZONE=${paths[index]}" in lines)
        }
    }

    @Test
    fun thermalZones_compareMixedUnitsAndIgnoreInvalidSamples() {
        zone(0, "g3d", "68")
        zone(1, "sgpu", "650")
        zone(2, "gpu", "55500")
        zone(3, "BIG", "73000")
        zone(4, "MID0", "752")
        zone(5, "LITTLE", "63")
        zone(6, "PRIME", "2147483647")
        zone(7, "gpu-skin", "92000")
        zone(8, "cpu0", "unavailable")
        val snapshot = GameDietRepository.parseSnapshotOutput(scan())
        assertEquals(68_000, snapshot.gpuTempMilliC)
        assertEquals(75_200, snapshot.cpuTempMilliC)
    }

    @Test
    fun thermalZones_keepTemporaryFailuresAndRescanStaleCache() {
        val cached = zone(0, "MALI", null)
        val other = zone(1, "mtktscpu", "422")
        val first = scan()
        assertTrue("ZONE=$cached" in first.lines())
        assertNull(GameDietRepository.parseSnapshotOutput(first).gpuTempMilliC)
        node("$cached/temp", "45600")
        val second = GameDietRepository.parseSnapshotOutput(scan(cached, other))
        assertEquals(45_600, second.gpuTempMilliC)
        assertEquals(42_200, second.cpuTempMilliC)
        node("$other/type", "skin")
        zone(2, "PRIME", "71")
        val last = scan(cached, other)
        assertFalse("ZONE=$other" in last.lines())
        assertEquals(1, last.lines().count { it == "ZONE=$cached" })
        assertEquals(71_000, GameDietRepository.parseSnapshotOutput(last).cpuTempMilliC)
    }
}
