package com.secureqr.android

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import androidx.activity.ComponentActivity
import androidx.fragment.app.FragmentActivity
import androidx.compose.animation.core.Animatable
import com.secureqr.core.DiagnosticLog
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.secureqr.core.QrPayloadKind
import com.secureqr.core.PqcQr
import com.secureqr.core.OrganizationEnrollment
import com.secureqr.core.SecureQr
import com.secureqr.core.SmartContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SupportDiagnostics.initialize(applicationContext)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.decorView.importantForContentCapture =
                View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(0),
            navigationBarStyle = SystemBarStyle.dark(0),
        )
        val session = ViewModelProvider(this)[XqrSession::class.java]
        val appLock = ViewModelProvider(this)[AppLockController::class.java]
        appLock.bind(this)
        setContent { XqrClipboardProvider { SecureQrApp(session, appLock, onExit = ::finish) } }
    }
    override fun onResume() { super.onResume(); SupportDiagnostics.event(DiagnosticLog.Event.RESUME) }
    override fun onPause() { SupportDiagnostics.event(DiagnosticLog.Event.PAUSE); super.onPause() }
}


internal sealed interface Page {
    data object Home : Page
    data object Organization : Page
    data object NewOrganization : Page
    data object ChooseOrganization : Page
    data object Settings : Page
    data object EncryptionSettings : Page
    data object ExpirySettings : Page
    data object AppLockSettings : Page
    data class OrganizationDetail(val id: String) : Page
    data class Enrollment(val org: OrganizationKeys.Info, val step: Int = 0) : Page
    data class Acquire(val purpose: QrPurpose) : Page
    data class Camera(val purpose: QrPurpose) : Page
    data class Join(val code: String) : Page
    data class Create(val org: OrganizationKeys.Info, val step: Int = 0) : Page
    data class Preview(val bitmap: Bitmap, val enrollment: Boolean = false, val artifactId: String? = null) : Page
    data class Label(val bitmap: Bitmap, val enrollment: Boolean, val artifactId: String? = null) : Page
    data class PreparingQr(val bitmap: Bitmap, val enrollment: Boolean) : Page
    data class RestoreQr(val id: String, val enrollment: Boolean, val label: Boolean) : Page
    data class Unlock(val code: String) : Page
    data class Result(val decoded: SecureQr.Decoded, val organizationName: String, val organizationId: String) : Page
}

internal enum class QrPurpose(
    @param:StringRes val title: Int,
    @param:StringRes val description: Int,
    @param:StringRes val scanTitle: Int,
    @param:StringRes val invalidCode: Int,
) {
    Message(
        R.string.open_title, R.string.open_description,
        R.string.scan_title, R.string.error_image,
    ),
    Enrollment(
        R.string.join_organization, R.string.join_organization_scan,
        R.string.join_organization, R.string.error_enrollment_open,
    );

    @StringRes
    fun problem(code: String?): Int? {
        if (code == null) return invalidCode
        val kind = QrPayloadKind.classify(code)
        if (this == Message && kind == QrPayloadKind.ENROLLMENT) return R.string.enrollment_use_institutions
        val accepted = when (this) {
            Message -> kind == QrPayloadKind.MESSAGE
            Enrollment -> kind == QrPayloadKind.ENROLLMENT
        }
        return if (accepted) null else invalidCode
    }

    fun nextPage(code: String): Page = when (this) {
        Message -> Page.Unlock(code)
        Enrollment -> Page.Join(code)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
private val privateInput = PlatformTextInputInterceptor { request, next ->
    next.startInputMethod(
        PlatformTextInputMethodRequest { attributes ->
            request.createInputConnection(attributes).also {
                attributes.imeOptions =
                    attributes.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            }
        },
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SecureQrApp(session: XqrSession, appLock: AppLockController, onExit: () -> Unit) {
    var page by session
    var reportOpen by remember { mutableStateOf(false) }
    val bodyEntry = remember(page) { Animatable(if (page is Page.Camera) 1f else 0f) }
    LaunchedEffect(bodyEntry) { bodyEntry.animateTo(1f, tween(260)) }
    LaunchedEffect(page, appLock.locked) {
        SupportDiagnostics.screen = if (appLock.locked) DiagnosticLog.Screen.LOCKED else page.diagnosticScreen()
        SupportDiagnostics.event(DiagnosticLog.Event.ROUTE)
        if (appLock.locked) reportOpen = false
    }
    ShakeToReport(!appLock.locked && !reportOpen) {
        SupportDiagnostics.event(DiagnosticLog.Event.REPORT_OPEN); reportOpen = true
    }
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val reveal by animateFloatAsState(if (appLock.locked) 0f else 1f, tween(240), label = "authenticated-reveal")
    LaunchedEffect(appLock.locked) {
        if (appLock.locked) { focus.clearFocus(force = true); keyboard?.hide() }
    }
    var exportPreparing by remember { mutableStateOf(false) }
    val imagePicker = rememberLauncherForActivityResult(localImagePicker) { session.imageSelected(app, it) }
    val fileExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) {
        session.exportSelected(app, it)
    }
    LaunchedEffect(session) { session.resumeOperations(app) }
    fun chooseImage(purpose: QrPurpose) {
        if (session.beginPick(purpose)) {
            try { imagePicker.launch(arrayOf("image/*")) }
            catch (_: ActivityNotFoundException) { session.pickerFailed() }
        }
    }
    fun saveImage(bitmap: Bitmap, name: String) {
        if (exportPreparing || session.exportBusy) return
        exportPreparing = true
        session.exportNotice = null
        val retained = session.retainedArtifacts()
        scope.launch {
            try {
                val artifact = withContext(Dispatchers.IO) { SavedQrArtifacts.save(app, bitmap, retained) }
                if (session.beginExport(artifact.id, name)) {
                    try { fileExporter.launch(name) }
                    catch (_: ActivityNotFoundException) { session.exportFailed() }
                }
            } catch (canceled: kotlinx.coroutines.CancellationException) { throw canceled }
            catch (_: Exception) { session.exportFailed() }
            finally { exportPreparing = false }
        }
    }
    fun goBack() {
        page = when (val current = page) {
            Page.Home, Page.Organization, Page.ChooseOrganization, Page.Settings -> Page.Home
            Page.AppLockSettings, Page.EncryptionSettings, Page.ExpirySettings -> Page.Settings
            Page.NewOrganization, is Page.OrganizationDetail -> Page.Organization
            is Page.Enrollment -> if (current.step > 0) current.copy(step = current.step - 1) else Page.OrganizationDetail(current.org.id)
            is Page.Acquire -> if (current.purpose == QrPurpose.Enrollment) Page.Organization else Page.Home
            is Page.PreparingQr, is Page.RestoreQr -> Page.Home
            is Page.Preview -> if (current.enrollment) Page.Organization else Page.Home
            is Page.Label -> Page.Preview(current.bitmap, current.enrollment, current.artifactId)
            is Page.Camera -> if (current.purpose == QrPurpose.Message) Page.Home else Page.Organization
            is Page.Join -> Page.Camera(QrPurpose.Enrollment)
            is Page.Create -> if (current.step > 0) current.copy(step = current.step - 1) else Page.ChooseOrganization
            is Page.Unlock, is Page.Result -> Page.Camera(QrPurpose.Message)
        }
    }
    ObserveScreenExit(
        clearOnDispose = false,
        clear = {
            page = when (val current = page) {
                Page.Organization, Page.NewOrganization, is Page.Enrollment -> Page.Organization
                is Page.Create -> Page.Home
                is Page.Join -> if (appLock.enabled) current else Page.Organization
                is Page.Unlock -> if (appLock.enabled) current else Page.Home
                is Page.Result -> Page.Home
                else -> current
            }
        },
    )
    BackHandler(enabled = !appLock.locked && page != Page.Home) { goBack() }
    BackHandler(enabled = appLock.locked) { onExit() }
    XqrTheme {
        InterceptPlatformTextInput(interceptor = privateInput) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background,
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .imePadding(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
                    val compactWindow = maxHeight.value / LocalDensity.current.fontScale < 560f
                    if (reportOpen && !appLock.locked) ProblemReportScreen { reportOpen = false }
                    if (appLock.locked) AppLockedScreen(appLock)
                    else Column(
                        modifier = Modifier
                            .graphicsLayer {
                                alpha = reveal
                            }
                            .widthIn(max = if (page is Page.Camera) androidx.compose.ui.unit.Dp.Infinity else 560.dp)
                            .fillMaxWidth()
                            .fillMaxSize()
                            .padding(start = if (page is Page.Camera) 0.dp else if (compactWindow) 20.dp else 28.dp,
                                end = if (page is Page.Camera) 0.dp else if (compactWindow) 20.dp else 28.dp,
                                top = if (page is Page.Camera) 0.dp else 10.dp,
                                bottom = if (page is Page.Camera) 0.dp else if (compactWindow) 10.dp else 24.dp),
                        verticalArrangement = Arrangement.spacedBy(if (compactWindow || keyboardOpen || page is Page.Camera) 10.dp else 40.dp),
                    ) {
                        if (!keyboardOpen && page !is Page.Camera) Box(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (page == Page.Home) {
                                Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button,
                                    onClickLabel = stringResource(R.string.app_lock_title),
                                    onClick = { page = Page.Settings }), contentAlignment = Alignment.Center) {
                                    XqrWordmark()
                                }
                            } else XqrWordmark()
                        }
                        Column(Modifier.fillMaxWidth().weight(1f).graphicsLayer { alpha = bodyEntry.value },
                            verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        when (val current = page) {
                            Page.Settings -> SettingsScreen({page=Page.AppLockSettings},{page=Page.EncryptionSettings},{page=Page.ExpirySettings})
                            Page.EncryptionSettings -> EncryptionSettingsScreen()
                            Page.ExpirySettings -> ExpirySettingsScreen(remember { MessageSettings.expiry(app) }) {
                                MessageSettings.saveExpiry(app,it); page=Page.Settings
                            }
                            Page.AppLockSettings -> AppLockSettingsScreen(appLock)
                            Page.Home -> HomeScreen(
                                onCreate = { page = Page.ChooseOrganization },
                                onOpen = { page = Page.Camera(QrPurpose.Message) },
                                onOrganization = { page = Page.Organization },
                            )
                            Page.Organization, Page.ChooseOrganization -> OrganizationListScreen(
                                choosing = current == Page.ChooseOrganization,
                                onSelect = { page = if (current == Page.ChooseOrganization) Page.Create(it)
                                    else Page.OrganizationDetail(it.id) },
                                onCreate = { page = Page.NewOrganization },
                                onJoin = { page = Page.Camera(QrPurpose.Enrollment) },
                            )
                            Page.NewOrganization -> NewOrganizationScreen { page = Page.OrganizationDetail(it.id) }
                            is Page.OrganizationDetail -> OrganizationDetailScreen(current.id,
                                onCreateMessage = { page = Page.Create(it) },
                                onInvite = { page = Page.Enrollment(it) })
                            is Page.Enrollment -> EnrollmentScreen(current.org, current.step,
                                onStep = { page = current.copy(step = it) }) {
                                if (page == current) page = Page.PreparingQr(it, enrollment = true)
                            }
                            is Page.Join -> JoinOrganizationScreen(current.code) {
                                if (page == current) page = Page.OrganizationDetail(it.id)
                            }
                            is Page.Create -> CreateScreen(
                                recipientCode = current.org.publicCode, organizationName = current.org.name, organizationId = current.org.id,
                                step = current.step, onStep = { page = current.copy(step = it) },
                                onCreated = { if (page == current) page = Page.PreparingQr(it, enrollment = false) },
                            )
                            is Page.PreparingQr -> PreparedQrScreen(current.bitmap, null,
                                session.retainedArtifacts(), onReady = {
                                    if (page == current) page = Page.Preview(it.bitmap, current.enrollment, it.id)
                                }, onClose = { page = Page.Home })
                            is Page.RestoreQr -> PreparedQrScreen(null, current.id,
                                session.retainedArtifacts(), onReady = {
                                    if (page == current) page = if (current.label) Page.Label(it.bitmap, current.enrollment, it.id)
                                        else Page.Preview(it.bitmap, current.enrollment, it.id)
                                }, onClose = { page = Page.Home })
                            is Page.Preview -> PreviewScreen(current.bitmap, current.enrollment,
                                exportBusy = exportPreparing || session.exportBusy, exportStatus = session.exportNotice,
                                onSave = ::saveImage, onPrint = { page = Page.Label(current.bitmap, current.enrollment, current.artifactId) })
                            is Page.Label -> LabelScreen(current.bitmap, current.enrollment,
                                exportPreparing || session.exportBusy, session.exportNotice, ::saveImage,
                                session.labelDots, session::selectLabelDots)
                            is Page.Acquire -> OpenScreen(
                                purpose = current.purpose,
                                onScan = { if (page == current) page = Page.Camera(current.purpose) },
                                onPick = { chooseImage(current.purpose) },
                                busy = session.pickerPurpose != null || session.readingImage,
                                imageError = session.imageIssue,
                            )
                            is Page.Camera -> ScanScreen(
                                purpose = current.purpose,
                                onCode = { if (page == current) page = current.purpose.nextPage(it) },
                                onPick = { chooseImage(current.purpose) },
                                imageBusy = session.pickerPurpose != null || session.readingImage,
                                imageError = session.imageIssue,
                                onClearImageError = { session.imageIssue = null },
                            )
                            is Page.Unlock -> UnlockScreen(
                                code = current.code,
                                onUnlocked = { decoded, name, id -> if (page == current) page = Page.Result(decoded, name, id) },
                            )
                            is Page.Result -> ResultScreen(current.decoded, current.organizationName, current.organizationId, onClose = ::goBack)
                        }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.HomeScreen(onCreate: () -> Unit, onOpen: () -> Unit, onOrganization: () -> Unit) {
    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HomeAction(R.string.open_title, primary = true, onClick = onOpen)
            HomeAction(R.string.create_title, onClick = onCreate)
            HomeAction(R.string.organizations_title, onClick = onOrganization)
        }
    }
}

@Composable
private fun HomeAction(@StringRes title: Int, primary: Boolean = false, onClick: () -> Unit) {
    XqrAction(title, Modifier.fillMaxWidth(), primary = primary, onClick = onClick)
}

@Composable
private fun PreparedQrScreen(bitmap: Bitmap?, id: String?, retained: Set<String>,
    onReady: (SavedQrArtifacts.Artifact) -> Unit, onClose: () -> Unit) {
    val app = LocalContext.current.applicationContext
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(bitmap, id) {
        val artifact = attempt { withContext(Dispatchers.IO) {
            if (id != null) SavedQrArtifacts.load(app, id)
            else SavedQrArtifacts.save(app, requireNotNull(bitmap), retained)
        } }
        if (artifact == null) failed = true else onReady(artifact)
    }
    if (failed) {
        StatusMessage(R.string.error_restore_qr, true)
        PrimaryAction(R.string.home_title, onClick = onClose)
    } else StatusMessage(R.string.saving_image)
}

@Composable
private fun ColumnScope.PreviewScreen(bitmap: Bitmap, enrollment: Boolean,
    exportBusy: Boolean, exportStatus: Int?, onSave: (Bitmap, String) -> Unit, onPrint: () -> Unit) {
    ScreenHeading(if (enrollment) R.string.enrollment_ready else R.string.preview_title,
        if (enrollment) R.string.enrollment_warning_short else null)
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth * .86f, maxHeight, 280.dp)
        Surface(color = Color.White, modifier = Modifier.size(side)) {
            Image(imageBitmap, stringResource(if (enrollment) R.string.enrollment_image else R.string.preview_image),
                modifier = Modifier.fillMaxSize())
        }
    }
    QrExportActions(bitmap, enrollment, exportBusy = exportBusy, exportStatus = exportStatus, onSave = onSave)
    OutlinedAction(R.string.print_label, onClick = onPrint)
}

@Composable
private fun ColumnScope.LabelScreen(bitmap: Bitmap, enrollment: Boolean, exportBusy: Boolean,
    exportStatus: Int?, onSave: (Bitmap, String) -> Unit, selectedDots: Int, onDots: (Int) -> Unit) {
    val context = LocalContext.current
    val dots = if (!enrollment && selectedDots == 240) 384 else selectedDots
    var error by remember { mutableStateOf<Int?>(null) }
    val prepared = remember(bitmap, dots) { runCatching { makeThermalLabelBitmap(bitmap, dots, dots) }.getOrNull() }
    Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
    ScreenHeading(R.string.print_label)
    Text(stringResource(if (enrollment) R.string.thermal_enrollment_hint else R.string.thermal_label_hint), style = MaterialTheme.typography.bodyMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (enrollment) androidx.compose.material3.FilterChip(shape = XqrControlShape, selected = dots == 240,
            onClick = { onDots(240); error = null }, label = { Text("30 × 30 mm") })
        androidx.compose.material3.FilterChip(shape = XqrControlShape, selected = dots == 320, onClick = { onDots(320); error = null },
            label = { Text("40 × 40 mm") })
        androidx.compose.material3.FilterChip(shape = XqrControlShape, selected = dots == 384, onClick = { onDots(384); error = null },
            label = { Text("50 × 50 mm") })
    }
    }
    if (prepared != null) QrExportActions(prepared, enrollment, thermal = true, exportBusy = exportBusy, exportStatus = exportStatus, onSave = onSave)
    else StatusMessage(R.string.error_label_too_small, true)
    OutlinedAction(R.string.system_print) {
        try { printQrLabel(context, bitmap, if (dots == 240) 30 else if (dots == 320) 40 else 50) }
        catch (_: Exception) { error = R.string.error_export }
    }
    error?.let { StatusMessage(it, true) }
}

@Composable
private fun QrExportActions(bitmap: Bitmap, enrollment: Boolean, thermal: Boolean = false,
    exportBusy: Boolean, exportStatus: Int?, onSave: (Bitmap, String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<Int?>(null) }
    val chooserTitle = stringResource(if (enrollment) R.string.share_enrollment else R.string.share_chooser)
    Actions {
        PrimaryAction(if (thermal) R.string.save_label_image else R.string.save_png, !busy && !exportBusy) {
            status = null
            onSave(bitmap, if (thermal) "xqr-label.png" else if (enrollment) "enrollment.png" else "qr.png")
        }
        OutlinedAction(if (thermal) R.string.share_label_image else R.string.share_png, !busy && !exportBusy) {
            status = null; busy = true
            scope.launch {
                try {
                    val shared = attempt {
                        val uri = withContext(Dispatchers.IO) { shareableQrPng(context, bitmap) }
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "image/png"; putExtra(Intent.EXTRA_STREAM, uri)
                            clipData = ClipData.newUri(context.contentResolver, "QR", uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(send, chooserTitle))
                    }
                    if (shared == null) status = R.string.error_export
                } finally { busy = false }
            }
        }
    }
    if (busy || exportBusy) StatusMessage(R.string.saving_image)
    exportStatus?.let { StatusMessage(it, it == R.string.error_export) }
    status?.let { StatusMessage(it, it == R.string.error_export) }
}

private val localImagePicker = object : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

@Composable
private fun OpenScreen(purpose: QrPurpose, onScan: () -> Unit, onPick: () -> Unit, busy: Boolean, imageError: Int?) {
    val context = LocalContext.current
    var askingPermission by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        askingPermission = false
        if (granted) onScan() else error = R.string.error_camera_permission
    }
    ScreenHeading(purpose.title, purpose.description)
    Actions {
        PrimaryAction(R.string.scan_camera, enabled = !busy && !askingPermission) {
            error = null
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) onScan()
            else { askingPermission = true; permission.launch(Manifest.permission.CAMERA) }
        }
        OutlinedAction(R.string.pick_image, enabled = !busy && !askingPermission, onClick = onPick)
    }
    if (busy) StatusMessage(R.string.reading_image)
    (imageError ?: error)?.let { StatusMessage(it, isError = true) }
}

@Composable
private fun ColumnScope.ScanScreen(purpose: QrPurpose, onCode: (String) -> Unit,
    onPick: () -> Unit, imageBusy: Boolean, imageError: Int?, onClearImageError: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controls = remember { ScannerControls() }
    var failed by remember { mutableStateOf(false) }
    var issue by remember { mutableStateOf<Int?>(null) }
    var checking by remember { mutableStateOf(false) }
    var cameraGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var permissionPending by remember { mutableStateOf(!cameraGranted) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraGranted = granted
        permissionPending = false
    }
    LaunchedEffect(Unit) {
        if (!cameraGranted) permission.launch(Manifest.permission.CAMERA)
    }
    ScannerPreview(
        modifier = Modifier.fillMaxWidth().weight(1f),
        controls = controls,
        active = cameraGranted && !permissionPending && !failed && issue == null && imageError == null && !imageBusy && !checking,
        busy = permissionPending || imageBusy || checking,
        message = issue ?: imageError ?: when {
            !cameraGranted && !permissionPending -> R.string.error_camera_permission
            failed -> R.string.error_camera
            else -> null
        },
        onCode = scanCode@ { code ->
            if (imageBusy || checking || failed || issue != null || imageError != null) return@scanCode
            checking = true
            scope.launch {
                try {
                    val problem = withContext(Dispatchers.Default) { purpose.problem(code) }
                    if (problem == null) onCode(code) else issue = problem
                } finally { checking = false }
            }
        },
        onError = {
            if (!imageBusy && !checking && issue == null) failed = true
        },
        onImage = onPick,
        onRetry = {
            failed = false
            issue = null
            onClearImageError()
            if (!cameraGranted) {
                permissionPending = true
                permission.launch(Manifest.permission.CAMERA)
            }
        },
    )
}

@Composable
private fun ColumnScope.ResultScreen(decoded: SecureQr.Decoded, organizationName: String, organizationId: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val deadline = decoded.getExpiresAtMillis()
    var expired by remember(decoded) { mutableStateOf(deadline > 0 && System.currentTimeMillis() >= deadline) }
    LaunchedEffect(decoded) {
        while (deadline > 0 && !expired) {
            kotlinx.coroutines.delay(minOf(1000L, (deadline-System.currentTimeMillis()).coerceAtLeast(1L)))
            expired = System.currentTimeMillis() >= deadline
        }
    }
    if (expired) { StatusMessage(R.string.message_expired); OutlinedAction(R.string.close_result,onClick=onClose); return }
    val text = decoded.getText()
    val links = remember(text) { SmartContent.links(text) }
    val singleLink = links.singleOrNull()?.takeIf {
        text.substring(0, it.start()).isBlank() && text.substring(it.end()).isBlank()
    }
    var failed by remember { mutableStateOf(false) }

    fun openLink(url: String) {
        if (!SecureQr.isValidHttpUrl(url)) { failed = true; return }
        val browser = Intent(Intent.ACTION_VIEW, Uri.parse(url).normalizeScheme()).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            selector = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
        }
        try { context.startActivity(browser) }
        catch (_: ActivityNotFoundException) { failed = true }
        catch (_: SecurityException) { failed = true }
    }

    ScreenHeading(R.string.result_title)
    OrganizationIdentity(organizationName, organizationId)
    PagedMessage(text, singleLink != null, ::openLink, Modifier.weight(1f))
    Actions {
        if (singleLink != null) PrimaryAction(R.string.open_browser) { openLink(singleLink.url()) }
        OutlinedAction(R.string.copy_content) { copyXqrText(context, text) }
        OutlinedAction(R.string.close_result, onClick = onClose)
    }
    if (failed) StatusMessage(R.string.error_browser, isError = true)
}

@Composable
internal fun ScreenHeading(@StringRes title: Int, @StringRes description: Int? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(title),
            modifier = Modifier.fillMaxWidth().semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        if (description != null) {
            Text(
                text = stringResource(description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun Actions(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
internal fun PrimaryAction(@StringRes label: Int, enabled: Boolean = true, onClick: () -> Unit) {
    XqrAction(label, Modifier.fillMaxWidth(), primary = true, enabled = enabled, onClick = onClick)
}

@Composable
internal fun OutlinedAction(@StringRes label: Int, enabled: Boolean = true, onClick: () -> Unit) {
    XqrAction(label, Modifier.fillMaxWidth(), enabled = enabled, onClick = onClick)
}

@Composable
internal fun StatusMessage(@StringRes text: Int, isError: Boolean = false, argument: Int? = null) {
    LaunchedEffect(text, isError) { if (isError) SupportDiagnostics.event(DiagnosticLog.Event.UI_ERROR) }
    Surface(
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = XqrControlShape,
        color = if (isError) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Text(
            text = if (argument == null) stringResource(text) else stringResource(text, argument),
            modifier = Modifier.padding(8.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
internal fun ObserveScreenExit(clearOnDispose: Boolean = true, clear: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val clearScreen by rememberUpdatedState(clear)
    DisposableEffect(owner, clearOnDispose) {
        val listener = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) clearScreen()
        }
        owner.lifecycle.addObserver(listener)
        onDispose {
            owner.lifecycle.removeObserver(listener)
            if (clearOnDispose) clearScreen()
        }
    }
}

internal suspend fun <T> attempt(operation: suspend () -> T): T? =
    try {
        operation()
    } catch (canceled: kotlinx.coroutines.CancellationException) {
        throw canceled
    } catch (failure: Exception) {
        SupportDiagnostics.failure(DiagnosticLog.Event.OPERATION_FAILED, failure)
        null
    }

