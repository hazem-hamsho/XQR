package com.secureqr.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.*
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.secureqr.core.QrArtifactStore
import com.secureqr.core.DiagnosticLog
import kotlinx.coroutines.*
import kotlin.reflect.KProperty

/** Only encrypted artifacts and nonsecret route/operation metadata enter SavedStateHandle. */
internal class XqrSession(private val saved: SavedStateHandle) : ViewModel() {
    private var current by mutableStateOf(restore(saved["route"]))
    private var revision: Int = saved["revision"] ?: 0
    var pickerPurpose by mutableStateOf(purpose(saved["pickerPurpose"]))
        private set
    var readingImage by mutableStateOf(false)
        private set
    var imageIssue by mutableStateOf<Int?>(null)
    var exportNotice by mutableStateOf<Int?>(null)
    var exportWriting by mutableStateOf(false)
        private set
    var labelDots by mutableIntStateOf((saved.get<Int>("labelDots") ?: 384).takeIf { it in setOf(240, 320, 384) } ?: 384)
        private set
    fun selectLabelDots(value: Int) {
        require(value in setOf(240, 320, 384))
        labelDots = value
        saved["labelDots"] = value
    }
    private var exportId by mutableStateOf(saved.get<String>("exportId"))
    val exportBusy: Boolean get() = exportId != null || exportWriting

    operator fun getValue(owner: Any?, property: KProperty<*>): Page = current
    operator fun setValue(owner: Any?, property: KProperty<*>, value: Page) = navigate(value)
    fun navigate(value: Page) {
        if (value == current) return
        current = value
        revision = if (revision == Int.MAX_VALUE) 0 else revision + 1
        saved["revision"] = revision
        saved["route"] = checkpoint(value)
        imageIssue = null
    }
    fun retainedArtifacts(): Set<String> = buildSet {
        exportId?.let(::add)
        when (val p = current) {
            is Page.Preview -> p.artifactId?.let(::add)
            is Page.Label -> p.artifactId?.let(::add)
            is Page.RestoreQr -> add(p.id)
            else -> Unit
        }
    }
    fun beginPick(purpose: QrPurpose): Boolean {
        if (readingImage || pickerPurpose != null) return false
        imageIssue = null
        SupportDiagnostics.event(DiagnosticLog.Event.IMAGE_PICK)
        pickerPurpose = purpose
        saved["pickerPurpose"] = purpose.name
        saved["pickerRevision"] = revision
        return true
    }
    fun pickerFailed() {
        pickerPurpose = null; saved.remove<String>("pickerPurpose")
        imageIssue = R.string.error_image
    }
    fun imageSelected(context: Context, uri: Uri?) {
        val requested = pickerPurpose
        val expected = saved.get<Int>("pickerRevision") ?: revision
        pickerPurpose = null
        saved.remove<String>("pickerPurpose")
        saved.remove<Int>("pickerRevision")
        if (uri != null && requested != null && expected == revision) {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            catch (_: SecurityException) { /* Some providers grant temporary access only. */ }
            saved["readUri"] = uri.toString(); saved["readPurpose"] = requested.name
            saved["readRevision"] = expected
            readImage(context.applicationContext, uri, requested, expected)
        }
    }
    private fun readImage(app: Context, uri: Uri, requested: QrPurpose, expected: Int) {
        if (readingImage) return
        readingImage = true
        viewModelScope.launch {
            try {
                val code = findQrInImage(app.contentResolver, uri)
                val problem = withContext(cryptoDispatcher) { requested.problem(code) }
                if (expected == revision) {
                    if (problem == null && code != null) navigate(requested.nextPage(code))
                    else imageIssue = problem ?: requested.invalidCode
                }
            } catch (canceled: CancellationException) { throw canceled }
            catch (error: Exception) { SupportDiagnostics.failure(DiagnosticLog.Event.IMAGE_READ_ERROR, error); if (expected == revision) imageIssue = requested.invalidCode }
            finally {
                saved.remove<String>("readUri"); saved.remove<String>("readPurpose")
                saved.remove<Int>("readRevision"); readingImage = false
            }
        }
    }
    fun beginExport(id: String, name: String): Boolean {
        if (exportBusy || !QrArtifactStore.isValidId(id)) return false
        exportNotice = null
        SupportDiagnostics.event(DiagnosticLog.Event.EXPORT_START)
        exportId = id; saved["exportId"] = id; saved["exportName"] = name
        return true
    }
    fun exportFailed() {
        SupportDiagnostics.event(DiagnosticLog.Event.EXPORT_ERROR)
        clearExport(); exportNotice = R.string.error_export
    }
    fun exportSelected(context: Context, uri: Uri?) {
        if (uri == null) { clearExport(); return }
        if (exportId == null) { exportNotice = R.string.error_export; return }
        try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        catch (_: SecurityException) { /* The active activity grant can still be used. */ }
        saved["exportUri"] = uri.toString()
        writeExport(context.applicationContext, uri)
    }
    private fun writeExport(app: Context, uri: Uri) {
        val id = exportId ?: return
        if (exportWriting) return
        exportWriting = true
        viewModelScope.launch {
            var success = false
            try {
                // Finish a bounded write even when the hosting activity is recreated/finished.
                withContext(NonCancellable + Dispatchers.IO) {
                    SavedQrArtifacts.writeTo(app, id, uri)
                    success = true
                }
            } catch (error: Exception) { SupportDiagnostics.failure(DiagnosticLog.Event.EXPORT_ERROR, error) }
            finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    SupportDiagnostics.event(if (success) DiagnosticLog.Event.EXPORT_OK else DiagnosticLog.Event.EXPORT_ERROR)
                    clearExport(); exportWriting = false
                    exportNotice = if (success) R.string.image_saved else R.string.error_export
                }
            }
        }
    }
    private fun clearExport() {
        exportId = null
        saved.remove<String>("exportId"); saved.remove<String>("exportName"); saved.remove<String>("exportUri")
    }
    fun resumeOperations(context: Context) {
        saved.get<String>("exportUri")?.let { writeExport(context.applicationContext, Uri.parse(it)) }
        val uri = saved.get<String>("readUri")
        val requested = purpose(saved["readPurpose"])
        val expected = saved.get<Int>("readRevision")
        if (uri != null && requested != null && expected == revision) readImage(context.applicationContext, Uri.parse(uri), requested, expected)
    }

    private fun checkpoint(page: Page): Bundle = Bundle().apply {
        when (page) {
            Page.Organization -> putString("kind", "organizations")
            Page.NewOrganization -> putString("kind", "organizations")
            Page.ChooseOrganization -> putString("kind", "choose")
            is Page.OrganizationDetail -> { putString("kind", "detail"); putString("id", page.id) }
            is Page.Camera -> { putString("kind", "camera"); putString("purpose", page.purpose.name) }
            is Page.Acquire -> { putString("kind", "acquire"); putString("purpose", page.purpose.name) }
            is Page.Preview -> { putString("kind", "preview"); putString("id", page.artifactId); putBoolean("enrollment", page.enrollment) }
            is Page.Label -> { putString("kind", "label"); putString("id", page.artifactId); putBoolean("enrollment", page.enrollment) }
            is Page.RestoreQr -> { putString("kind", if (page.label) "label" else "preview"); putString("id", page.id); putBoolean("enrollment", page.enrollment) }
            // No input fields, passwords, plaintext results, or private keys are serialized.
            else -> putString("kind", "home")
        }
    }
    private fun restore(bundle: Bundle?): Page = try {
        when (bundle?.getString("kind")) {
            "organizations" -> Page.Organization
            "choose" -> Page.ChooseOrganization
            "detail" -> bundle.getString("id")?.takeIf { it.matches(Regex("[a-f0-9]{64}")) }?.let(Page::OrganizationDetail) ?: Page.Home
            "camera" -> purpose(bundle.getString("purpose"))?.let(Page::Camera) ?: Page.Home
            "acquire" -> purpose(bundle.getString("purpose"))?.let(Page::Acquire) ?: Page.Home
            "preview", "label" -> bundle.getString("id")?.takeIf(QrArtifactStore::isValidId)?.let {
                Page.RestoreQr(it, bundle.getBoolean("enrollment"), bundle.getString("kind") == "label")
            } ?: Page.Home
            else -> Page.Home
        }
    } catch (_: RuntimeException) { Page.Home }
    private fun purpose(value: String?): QrPurpose? = QrPurpose.entries.firstOrNull { it.name == value }
}
