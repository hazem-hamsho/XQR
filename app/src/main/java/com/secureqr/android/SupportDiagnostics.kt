package com.secureqr.android

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.AtomicFile
import androidx.core.content.FileProvider
import com.secureqr.core.DiagnosticLog
import com.secureqr.core.SupportReport
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** All automatic inputs are typed constants; user text goes only into the explicit report. */
internal object SupportDiagnostics {
    private val log = DiagnosticLog(128)
    private val worker = Executors.newSingleThreadExecutor()
    private val scheduled = AtomicBoolean(false)
    private var store: AtomicFile? = null
    @Volatile var screen = DiagnosticLog.Screen.HOME

    @Synchronized fun initialize(context: Context) {
        if (store != null) return
        val file = File(context.noBackupFilesDir, "diagnostic-events-v1.txt")
        store = AtomicFile(file)
        try {
            if (file.length() in 1..65536) store!!.openRead().use { input ->
                val bytes = ByteArray(65537); var total = 0
                while (total < bytes.size) { val n = input.read(bytes, total, bytes.size - total); if (n < 0) break; total += n }
                if (total <= 65536) log.restore(String(bytes, 0, total, Charsets.UTF_8))
            }
        } catch (_: Exception) { }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, failure ->
            try { log.failure(DiagnosticLog.Event.CRASH, screen, System.currentTimeMillis(), failure); persist() }
            catch (_: Throwable) { }
            if (previous != null) previous.uncaughtException(thread, failure)
            else { android.os.Process.killProcess(android.os.Process.myPid()); kotlin.system.exitProcess(10) }
        }
        event(DiagnosticLog.Event.APP_START)
    }
    fun event(event: DiagnosticLog.Event) {
        log.record(event, screen, System.currentTimeMillis()); schedule()
    }
    fun failure(event: DiagnosticLog.Event, failure: Throwable) {
        log.failure(event, screen, System.currentTimeMillis(), failure); schedule()
    }
    private fun schedule() {
        if (store != null && scheduled.compareAndSet(false, true)) worker.execute {
            try { persist() } finally { scheduled.set(false) }
        }
    }
    @Synchronized private fun persist() {
        val target = store ?: return
        var output: java.io.FileOutputStream? = null
        try { output = target.startWrite(); output.write(log.snapshot().toByteArray(Charsets.UTF_8)); target.finishWrite(output) }
        catch (_: Exception) { if (output != null) target.failWrite(output) }
    }
    fun shareIntent(context: Context, description: String): Intent {
        val pkg = context.packageManager.getPackageInfo(context.packageName, 0)
        fun safe(value: String) = value.replace(Regex("[\\r\\n\\t]"), " ").take(80)
        val metadata = "App: XQR ${safe(pkg.versionName ?: "unknown")}\nAndroid API: ${Build.VERSION.SDK_INT}\n" +
            "Device: ${safe(Build.MANUFACTURER)} ${safe(Build.MODEL)}\nCreated UTC: ${java.time.Instant.now()}"
        val archive = SupportReport.create(description, metadata, log.snapshot())
        val directory = File(context.cacheDir, "diagnostic-reports").apply { check(isDirectory || mkdirs()) }
        val existing = directory.listFiles().orEmpty().filter { it.isFile && it.name.matches(Regex("xqr-report-[a-f0-9-]{36}\\.zip")) }
            .sortedByDescending { it.lastModified() }
        existing.forEachIndexed { index, file ->
            if (index >= 2 || System.currentTimeMillis() - file.lastModified() > 86_400_000L) file.delete()
        }
        val file = File(directory, "xqr-report-${UUID.randomUUID()}.zip")
        file.outputStream().use { it.write(archive) }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".qrfiles", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"; putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, "XQR support report", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}

internal fun Page.diagnosticScreen(): DiagnosticLog.Screen = when (this) {
    Page.Home -> DiagnosticLog.Screen.HOME
    Page.Organization -> DiagnosticLog.Screen.ORGANIZATIONS
    Page.ChooseOrganization -> DiagnosticLog.Screen.CHOOSE_ORGANIZATION
    Page.NewOrganization -> DiagnosticLog.Screen.NEW_ORGANIZATION
    Page.Settings, Page.AppLockSettings, Page.EncryptionSettings, Page.ExpirySettings -> DiagnosticLog.Screen.LOCK_SETTINGS
    is Page.OrganizationDetail -> DiagnosticLog.Screen.ORGANIZATION_DETAIL
    is Page.Create -> DiagnosticLog.Screen.CREATE
    is Page.Enrollment -> DiagnosticLog.Screen.ENROLLMENT
    is Page.Join -> DiagnosticLog.Screen.JOIN
    is Page.Camera, is Page.Acquire -> DiagnosticLog.Screen.CAMERA
    is Page.Unlock -> DiagnosticLog.Screen.UNLOCK
    is Page.Result -> DiagnosticLog.Screen.RESULT
    is Page.Preview, is Page.PreparingQr, is Page.RestoreQr -> DiagnosticLog.Screen.PREVIEW
    is Page.Label -> DiagnosticLog.Screen.LABEL
}
