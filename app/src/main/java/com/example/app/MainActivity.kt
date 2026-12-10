package com.example.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.text.InputType
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature

class MainActivity : AppCompatActivity() {

    private lateinit var storage: StorageHelper
    private val tabManager = TabManager()
    private lateinit var voiceInjector: VoiceChatInjector

    private lateinit var rootContainer: LinearLayout
    private lateinit var bannerError: LinearLayout
    private lateinit var tvLiveError: TextView
    private lateinit var webProgress: ProgressBar
    private lateinit var webviewContainer: FrameLayout
    private lateinit var homeContainer: View
    private lateinit var tvHomeLogo: TextView
    private lateinit var etHomeSearch: EditText
    private lateinit var tvSearchEngine: TextView
    private lateinit var gridShortcuts: GridLayout
    private lateinit var bannerVoice: LinearLayout
    private lateinit var tvVoiceStatus: TextView
    private lateinit var tabsContainer: LinearLayout
    private lateinit var etBottomUrl: EditText
    private lateinit var tvTabCounter: TextView

    private var fileUploadCallback: ValueCallback<Array<Uri>>? = null
    private var pendingCameraUri: Uri? = null
    private var pendingWebPermissionRequest: PermissionRequest? = null

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val results = mutableListOf<Uri>()
        if (result.resultCode == RESULT_OK) {
            val data = result.data
            val clipData = data?.clipData
            if (clipData != null) {
                for (i in 0 until clipData.itemCount) {
                    clipData.getItemAt(i).uri?.let { results.add(it) }
                }
            } else if (data?.data != null) {
                data.data?.let { results.add(it) }
            } else {
                pendingCameraUri?.let { results.add(it) }
            }
        }
        fileUploadCallback?.onReceiveValue(if (results.isEmpty()) null else results.toTypedArray())
        fileUploadCallback = null
        pendingCameraUri = null
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val webReq = pendingWebPermissionRequest
        if (webReq != null) {
            if (granted) webReq.grant(webReq.resources) else webReq.deny()
            pendingWebPermissionRequest = null
            return@registerForActivityResult
        }
        launchHybridFileChooser(granted)
    }

    private var pendingFileChooserParams: WebChromeClient.FileChooserParams? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        storage = StorageHelper(this)
        AdBlocker.enabled = storage.adBlockEnabled

        bindViews()
        setupVoice()
        setupListeners()
        applyThemeColors()
        renderShortcuts()

        val initialUrl = intent?.dataString
        createNewTab(initialUrl ?: "", select = true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val url = intent.dataString
        if (!url.isNullOrBlank()) {
            createNewTab(url, select = true)
        }
    }

    private fun bindViews() {
        rootContainer = findViewById(R.id.root_container)
        bannerError = findViewById(R.id.banner_error_audit)
        tvLiveError = findViewById(R.id.tv_live_error)
        webProgress = findViewById(R.id.web_progress)
        webviewContainer = findViewById(R.id.webview_container)
        homeContainer = findViewById(R.id.home_container)
        tvHomeLogo = findViewById(R.id.tv_home_logo)
        etHomeSearch = findViewById(R.id.et_home_search)
        tvSearchEngine = findViewById(R.id.tv_search_engine)
        gridShortcuts = findViewById(R.id.grid_shortcuts)
        bannerVoice = findViewById(R.id.banner_voice_live)
        tvVoiceStatus = findViewById(R.id.tv_voice_status)
        tabsContainer = findViewById(R.id.tabs_container)
        etBottomUrl = findViewById(R.id.et_bottom_url)
        tvTabCounter = findViewById(R.id.tv_tab_counter)
    }

    private fun setupVoice() {
        voiceInjector = VoiceChatInjector(
            context = this,
            onListeningState = { active, msg ->
                runOnUiThread {
                    bannerVoice.visibility = if (active) View.VISIBLE else View.GONE
                    tvVoiceStatus.text = msg
                    updateHeadsetTint(active)
                }
            },
            onResultText = { text ->
                runOnUiThread {
                    val tab = tabManager.currentTab()
                    val wv = tab?.webView
                    if (wv != null && tab.url.isNotBlank()) {
                        VoiceChatInjector.injectIntoWebChat(wv, text, storage.voiceAutoSend)
                        Toast.makeText(this, "Dictado insertado en el chat", Toast.LENGTH_SHORT).show()
                    } else {
                        etHomeSearch.setText(text)
                        loadInputUrl(text)
                    }
                }
            },
            onErrorReport = { err ->
                runOnUiThread { reportLiveError(err) }
            }
        )
    }

    private fun reportLiveError(msg: String) {
        bannerError.visibility = View.VISIBLE
        tvLiveError.text = msg
    }

    private fun setupListeners() {
        findViewById<Button>(R.id.btn_copy_live_error).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("BliteLiveError", tvLiveError.text))
            bannerError.visibility = View.GONE
            Toast.makeText(this, R.string.msg_copied, Toast.LENGTH_SHORT).show()
        }

        findViewById<ImageButton>(R.id.btn_home_settings).setOnClickListener {
            showQuickAppearanceDialog()
        }

        tvSearchEngine.setOnClickListener {
            storage.searchEngineIndex = (storage.searchEngineIndex + 1) % 4
            tvSearchEngine.text = storage.getSearchEngineName()
        }

        etHomeSearch.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)) {
                loadInputUrl(etHomeSearch.text.toString())
                true
            } else false
        }

        etBottomUrl.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)) {
                loadInputUrl(etBottomUrl.text.toString())
                true
            } else false
        }

        findViewById<ImageButton>(R.id.btn_nav_reload).setOnClickListener {
            tabManager.currentTab()?.webView?.reload()
        }

        findViewById<ImageButton>(R.id.btn_nav_back).setOnClickListener {
            val wv = tabManager.currentTab()?.webView
            if (wv != null && wv.canGoBack()) {
                wv.goBack()
            } else {
                showHomeForCurrentTab()
            }
        }

        findViewById<ImageButton>(R.id.btn_nav_forward).setOnClickListener {
            val wv = tabManager.currentTab()?.webView
            if (wv != null && wv.canGoForward()) wv.goForward()
        }

        findViewById<ImageButton>(R.id.btn_nav_broom).setOnClickListener {
            performSmartRamClean()
        }

        findViewById<ImageButton>(R.id.btn_strip_new_tab).setOnClickListener {
            createNewTab("", select = true)
        }

        findViewById<ImageButton>(R.id.btn_nav_new_tab).setOnClickListener {
            createNewTab("", select = true)
        }

        updateHeadsetTint(false)
        findViewById<ImageButton>(R.id.btn_nav_headset).setOnClickListener {
            triggerHeadsetVoice()
        }

        findViewById<ImageButton>(R.id.btn_nav_paste).setOnClickListener {
            pasteClipboardToActiveField()
        }

        tvTabCounter.setOnClickListener { showTabsDialog() }
        findViewById<ImageButton>(R.id.btn_nav_menu).setOnClickListener { showToolsMenu() }
    }

    private fun updateHeadsetTint(active: Boolean) {
        val btn = findViewById<ImageButton>(R.id.btn_nav_headset)
        val colorRes = if (active) R.color.accent_gold else R.color.white_pure
        btn.setColorFilter(ContextCompat.getColor(this, colorRes))
    }

    private fun pasteClipboardToActiveField() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        if (clip.isBlank()) {
            Toast.makeText(this, "Portapapeles vacío", Toast.LENGTH_SHORT).show()
            return
        }
        val tab = tabManager.currentTab()
        val wv = tab?.webView
        if (wv != null && tab.url.isNotBlank()) {
            VoiceChatInjector.injectIntoWebChat(wv, clip, false)
            Toast.makeText(this, "Texto pegado en la página", Toast.LENGTH_SHORT).show()
        } else {
            etHomeSearch.setText(clip)
            etHomeSearch.setSelection(clip.length)
            Toast.makeText(this, "Texto pegado en búsqueda", Toast.LENGTH_SHORT).show()
        }
    }

    private fun triggerHeadsetVoice() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)
            return
        }
        voiceInjector.toggleListening()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            voiceInjector.start()
        } else if (requestCode == 101) {
            reportLiveError("Permiso de micrófono denegado para dictado por voz.")
        }
    }

    private fun performSmartRamClean() {
        val (freedTabs, protectedTabs) = tabManager.sweepUnlockedRam()
        val current = tabManager.currentTab()
        if (current != null && !current.isLocked) {
            current.webView?.clearCache(false)
        }
        renderTabStrip()
        val msg = "RAM liberada: $freedTabs pestañas descargadas | $protectedTabs protegidas (🔒)"
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    private fun createNewTab(url: String, select: Boolean, incognito: Boolean = false) {
        val tab = BrowserTab(
            title = if (incognito) "Incógnito" else getString(R.string.new_tab),
            url = url,
            isIncognito = incognito
        )
        tabManager.addTab(tab, select)
        if (select) switchToTab(tabManager.activeIndex) else renderTabStrip()
    }

    private fun switchToTab(index: Int) {
        val tab = tabManager.tabs.getOrNull(index) ?: return
        tabManager.activeIndex = index
        webviewContainer.removeAllViews()

        if (tab.url.isBlank()) {
            webviewContainer.visibility = View.GONE
            homeContainer.visibility = View.VISIBLE
            etHomeSearch.setText("")
            etBottomUrl.setText("")
        } else {
            homeContainer.visibility = View.GONE
            webviewContainer.visibility = View.VISIBLE
            val wv = tab.webView ?: buildOptimizedWebView(tab).also {
                tab.webView = it
                it.loadUrl(tab.url)
            }
            (wv.parent as? ViewGroup)?.removeView(wv)
            webviewContainer.addView(wv, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ))
            etBottomUrl.setText(tab.url)
        }
        renderTabStrip()
    }

    private fun showHomeForCurrentTab() {
        val tab = tabManager.currentTab() ?: return
        if (!tab.isLocked) {
            tabManager.destroyWebView(tab)
            tab.url = ""
            tab.title = getString(R.string.new_tab)
        }
        webviewContainer.visibility = View.GONE
        homeContainer.visibility = View.VISIBLE
        etBottomUrl.setText("")
        renderTabStrip()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildOptimizedWebView(tab: BrowserTab): WebView {
        val wv = WebView(this)
        val s = wv.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = !tab.isIncognito
        s.databaseEnabled = !tab.isIncognito
        s.cacheMode = if (tab.isIncognito) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
        s.setSupportZoom(true)
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
        s.mediaPlaybackRequiresUserGesture = false
        s.allowFileAccess = true
        s.allowContentAccess = true
        applyDesktopAndDarkSettings(s)

        CookieManager.getInstance().setAcceptCookie(!tab.isIncognito)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, !tab.isIncognito)

        wv.addJavascriptInterface(
            WebTransferHelper.BlobBridge(this) { err -> runOnUiThread { reportLiveError(err) } },
            "BliteDownloader"
        )

        wv.setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
            WebTransferHelper.handleDownload(
                context = this,
                webView = wv,
                url = url,
                userAgent = userAgent,
                contentDisposition = contentDisposition,
                mimeType = mimetype,
                onError = { err -> reportLiveError(err) }
            )
        }

        wv.setOnLongClickListener {
            val hit = wv.hitTestResult
            val imgUrl = hit.extra
            if ((hit.type == WebView.HitTestResult.IMAGE_TYPE ||
                 hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) && !imgUrl.isNullOrBlank()) {
                AlertDialog.Builder(this)
                    .setTitle("Imagen detectada")
                    .setItems(arrayOf("Descargar imagen", "Copiar enlace de imagen")) { _, which ->
                        if (which == 0) {
                            WebTransferHelper.handleDownload(
                                context = this,
                                webView = wv,
                                url = imgUrl,
                                userAgent = s.userAgentString,
                                contentDisposition = null,
                                mimeType = "image/jpeg",
                                onError = { err -> reportLiveError(err) }
                            )
                        } else {
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("ImageUrl", imgUrl))
                            Toast.makeText(this, R.string.msg_copied, Toast.LENGTH_SHORT).show()
                        }
                    }.show()
                true
            } else {
                false
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                webProgress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                webProgress.progress = newProgress
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) {
                    tab.title = title
                    renderTabStrip()
                }
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.fileUploadCallback?.onReceiveValue(null)
                this@MainActivity.fileUploadCallback = filePathCallback
                this@MainActivity.pendingFileChooserParams = fileChooserParams
                val hasCamPerm = ContextCompat.checkSelfPermission(
                    this@MainActivity, Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
                if (!hasCamPerm) {
                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                } else {
                    launchHybridFileChooser(true)
                }
                return true
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                if (request == null) return
                runOnUiThread {
                    val needsCam = request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
                    val hasCam = ContextCompat.checkSelfPermission(
                        this@MainActivity, Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                    if (needsCam && !hasCam) {
                        pendingWebPermissionRequest = request
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    } else {
                        request.grant(request.resources)
                    }
                }
            }
        }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val reqUrl = request?.url?.toString()
                val pageHost = try { Uri.parse(tab.url).host } catch (_: Exception) { null }
                if (AdBlocker.shouldBlock(reqUrl, pageHost)) {
                    return AdBlocker.emptyResponse()
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (!url.isNullOrBlank()) {
                    tab.url = url
                    if (tab == tabManager.currentTab()) etBottomUrl.setText(url)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (!url.isNullOrBlank() && !tab.isIncognito) {
                    storage.addHistory(tab.title, url)
                }
                renderTabStrip()
            }
        }
        return wv
    }

    private fun launchHybridFileChooser(includeCamera: Boolean) {
        try {
            val params = pendingFileChooserParams
            pendingFileChooserParams = null
            val allowMultiple = params?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
            val camUri = if (includeCamera) WebTransferHelper.createCameraFileUri(this) else null
            pendingCameraUri = camUri
            val chooser = WebTransferHelper.buildFileChooserIntent(params?.acceptTypes, allowMultiple, camUri)
            fileChooserLauncher.launch(chooser)
        } catch (e: Exception) {
            fileUploadCallback?.onReceiveValue(null)
            fileUploadCallback = null
            pendingCameraUri = null
            reportLiveError("Error al abrir selector: ${e.message}")
        }
    }

    private fun applyDesktopAndDarkSettings(s: WebSettings) {
        s.userAgentString = if (storage.desktopMode) {
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        } else {
            WebSettings.getDefaultUserAgent(this)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(s, storage.forceDarkWeb)
        }
    }

    private fun loadInputUrl(raw: String) {
        val clean = raw.trim()
        if (clean.isEmpty()) return
        hideKeyboard()
        val targetUrl = when {
            clean.startsWith("http://") || clean.startsWith("https://") -> clean
            clean.contains(".") && !clean.contains(" ") -> "https://$clean"
            else -> storage.buildSearchUrl(clean)
        }
        val tab = tabManager.currentTab() ?: return
        tab.url = targetUrl
        switchToTab(tabManager.activeIndex)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        currentFocus?.let { imm.hideSoftInputFromWindow(it.windowToken, 0) }
    }

    private fun renderTabStrip() {
        tabsContainer.removeAllViews()
        tvTabCounter.text = tabManager.tabs.size.toString()
        val inflater = LayoutInflater.from(this)

        tabManager.tabs.forEachIndexed { index, tab ->
            val pill = inflater.inflate(R.layout.item_tab_pill, tabsContainer, false)
            val isActive = index == tabManager.activeIndex
            pill.setBackgroundResource(if (isActive) R.drawable.bg_tab_active else R.drawable.bg_tab_inactive)

            val tvTitle = pill.findViewById<TextView>(R.id.tv_tab_title)
            val btnLock = pill.findViewById<ImageButton>(R.id.btn_tab_lock)

            tvTitle.text = tab.title.ifBlank { getString(R.string.new_tab) }
            btnLock.setImageResource(if (tab.isLocked) R.drawable.ic_lock_closed else R.drawable.ic_lock_open)

            pill.setOnClickListener { switchToTab(index) }
            pill.setOnLongClickListener {
                if (tab.isLocked) {
                    Toast.makeText(this, "Pestaña bloqueada (🔒). Desbloquéala para cerrar.", Toast.LENGTH_SHORT).show()
                } else {
                    tabManager.closeTab(index)
                    if (tabManager.tabs.isEmpty()) createNewTab("", select = true)
                    else switchToTab(tabManager.activeIndex)
                }
                true
            }

            btnLock.setOnClickListener {
                tab.isLocked = !tab.isLocked
                renderTabStrip()
                val st = if (tab.isLocked) "Protegida contra limpieza RAM (🔒)" else "Desbloqueada (🔓)"
                Toast.makeText(this, st, Toast.LENGTH_SHORT).show()
            }

            tabsContainer.addView(pill)
        }
    }

    private fun renderShortcuts() {
        gridShortcuts.removeAllViews()
        val inflater = LayoutInflater.from(this)
        storage.getShortcuts().forEachIndexed { idx, item ->
            val v = inflater.inflate(R.layout.item_shortcut, gridShortcuts, false)
            v.findViewById<TextView>(R.id.tv_shortcut_badge).text = item.title.take(1).uppercase()
            v.findViewById<TextView>(R.id.tv_shortcut_name).text = item.title
            v.setOnClickListener { loadInputUrl(item.url) }
            v.setOnLongClickListener {
                storage.removeShortcut(idx)
                renderShortcuts()
                Toast.makeText(this, "Acceso eliminado", Toast.LENGTH_SHORT).show()
                true
            }
            gridShortcuts.addView(v)
        }
        val addView = inflater.inflate(R.layout.item_shortcut, gridShortcuts, false)
        addView.findViewById<TextView>(R.id.tv_shortcut_badge).text = "+"
        addView.findViewById<TextView>(R.id.tv_shortcut_name).text = getString(R.string.add_shortcut)
        addView.setOnClickListener { showAddShortcutDialog() }
        gridShortcuts.addView(addView)
    }

    private fun showAddShortcutDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }
        val etName = EditText(this).apply { hint = "Nombre (ej. DeepSeek)" }
        val etUrl = EditText(this).apply {
            hint = "URL (ej. https://deepseek.com)"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
        }
        box.addView(etName)
        box.addView(etUrl)
        AlertDialog.Builder(this)
            .setTitle("Añadir acceso directo")
            .setView(box)
            .setPositiveButton("Guardar") { _, _ ->
                val u = etUrl.text.toString().trim()
                if (u.isNotEmpty()) {
                    storage.addShortcut(etName.text.toString().trim(), u)
                    renderShortcuts()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun applyThemeColors() {
        val bg = ContextCompat.getColor(this, if (storage.useAmoledPure) R.color.bg_amoled else R.color.bg_primary)
        rootContainer.setBackgroundColor(bg)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        tvHomeLogo.text = storage.homeTitle
        tvSearchEngine.text = storage.getSearchEngineName()
        applyNavIconSpacing(storage.navIconSpacingDp)
    }

    private fun showQuickAppearanceDialog() {
        val options = arrayOf(
            "Fondo Negro Puro AMOLED: ${if (storage.useAmoledPure) "ON" else "OFF"}",
            "Auto-enviar tras dictado de voz: ${if (storage.voiceAutoSend) "ON" else "OFF"}",
            "Cambiar título central (${storage.homeTitle})"
        )
        AlertDialog.Builder(this)
            .setTitle("Personalización rápida")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> { storage.useAmoledPure = !storage.useAmoledPure; applyThemeColors() }
                    1 -> { storage.voiceAutoSend = !storage.voiceAutoSend }
                    2 -> {
                        val et = EditText(this).apply { setText(storage.homeTitle) }
                        AlertDialog.Builder(this).setTitle("Título central").setView(et)
                            .setPositiveButton("Aplicar") { _, _ ->
                                storage.homeTitle = et.text.toString(); applyThemeColors()
                            }.setNegativeButton("Cancelar", null).show()
                    }
                }
            }.show()
    }

    private fun showTabsDialog() {
        val names = tabManager.tabs.map {
            (if (it.isLocked) "🔒 " else "🔓 ") + it.title.ifBlank { getString(R.string.new_tab) }
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Pestañas (${tabManager.tabs.size})")
            .setItems(names) { _, which -> switchToTab(which) }
            .setPositiveButton("+ Nueva") { _, _ -> createNewTab("", select = true) }
            .setNeutralButton("Limpiar RAM (🔓)") { _, _ -> performSmartRamClean() }
            .show()
    }

    private fun getRamUsageText(): String {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val rt = Runtime.getRuntime()
        val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
        return "App Heap: ${usedMb} MB | Libre: ${memInfo.availMem / (1024 * 1024)} MB"
    }

    private fun showToolsMenu() {
        val host = try { Uri.parse(tabManager.currentTab()?.url ?: "").host } catch (_: Exception) { null }
        val items = arrayOf(
            "🛡️ AdBlock: ${if (AdBlocker.enabled) "ON" else "OFF"} (${AdBlocker.blockedCount.get()} bloqueados)",
            "🌐 AdBlock en este sitio: ${if (AdBlocker.isWhitelisted(host)) "Pausado" else "Activo"}",
            "🖥️ Modo Escritorio: ${if (storage.desktopMode) "ON" else "OFF"}",
            "🌙 Modo Nocturno Web: ${if (storage.forceDarkWeb) "ON" else "OFF"}",
            "📋 Pegar e ir desde portapapeles",
            "🔍 Buscar en la página",
            "🕶️ Nueva pestaña incógnito",
            "📜 Historial reciente",
            "📊 Monitor RAM (${getRamUsageText()})",
            "⚙️ Ajustes personales"
        )
        AlertDialog.Builder(this).setTitle("Utilidades Blite").setItems(items) { _, which ->
            when (which) {
                0 -> { AdBlocker.enabled = !AdBlocker.enabled; storage.adBlockEnabled = AdBlocker.enabled; tabManager.currentTab()?.webView?.reload() }
                1 -> if (!host.isNullOrBlank()) { AdBlocker.toggleWhitelist(host); tabManager.currentTab()?.webView?.reload() }
                2 -> { storage.desktopMode = !storage.desktopMode; tabManager.currentTab()?.webView?.let { applyDesktopAndDarkSettings(it.settings); it.reload() } }
                3 -> { storage.forceDarkWeb = !storage.forceDarkWeb; tabManager.currentTab()?.webView?.let { applyDesktopAndDarkSettings(it.settings); it.reload() } }
                4 -> {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                    if (clip.isNotBlank()) loadInputUrl(clip)
                }
                5 -> showFindInPageDialog()
                6 -> createNewTab("", select = true, incognito = true)
                7 -> showHistoryDialog()
                8 -> Toast.makeText(this, getRamUsageText(), Toast.LENGTH_LONG).show()
                9 -> showPersonalSettingsDialog()
            }
        }.show()
    }

    private fun applyNavIconSpacing(spacingDp: Int) {
        val density = resources.displayMetrics.density
        val px = (spacingDp * density).toInt()
        val halfPx = px / 2

        val urlBox = findViewById<View>(R.id.mini_url_box)
        (urlBox.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.marginEnd = halfPx
            urlBox.layoutParams = lp
        }

        val navIds = intArrayOf(
            R.id.btn_nav_reload,
            R.id.btn_nav_back,
            R.id.btn_nav_forward,
            R.id.btn_nav_broom,
            R.id.btn_nav_new_tab,
            R.id.btn_nav_headset,
            R.id.btn_nav_paste,
            R.id.tv_tab_counter,
            R.id.btn_nav_menu
        )
        for (id in navIds) {
            val v = findViewById<View>(id)
            (v.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.marginStart = halfPx
                lp.marginEnd = if (id == R.id.btn_nav_menu) 0 else halfPx
                v.layoutParams = lp
            }
        }
    }

    private fun showPersonalSettingsDialog() {
        val initialSpacing = storage.navIconSpacingDp
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(52, 32, 52, 20)
        }
        val tvLabel = TextView(this).apply {
            text = "Distancia entre iconos: ${initialSpacing} dp"
            textSize = 15f
            setPadding(0, 0, 0, 20)
        }
        val seekBar = android.widget.SeekBar(this).apply {
            max = 14
            progress = initialSpacing
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: android.widget.SeekBar?, value: Int, fromUser: Boolean) {
                    tvLabel.text = "Distancia entre iconos: ${value} dp"
                    applyNavIconSpacing(value)
                }
                override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
                override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
            })
        }
        container.addView(tvLabel)
        container.addView(seekBar)

        AlertDialog.Builder(this)
            .setTitle("Ajustes personales")
            .setView(container)
            .setPositiveButton("Guardar") { _, _ ->
                storage.navIconSpacingDp = seekBar.progress
                applyNavIconSpacing(seekBar.progress)
            }
            .setNegativeButton("Cancelar") { _, _ ->
                applyNavIconSpacing(initialSpacing)
            }
            .show()
    }

    private fun showFindInPageDialog() {
        val wv = tabManager.currentTab()?.webView ?: return
        val et = EditText(this).apply { hint = "Texto a buscar..." }
        AlertDialog.Builder(this).setTitle("Buscar en la página").setView(et)
            .setPositiveButton("Buscar") { _, _ -> wv.findAllAsync(et.text.toString()) }
            .setNeutralButton("Limpiar") { _, _ -> wv.clearMatches() }.show()
    }

    private fun showHistoryDialog() {
        val list = storage.getHistory()
        if (list.isEmpty()) { Toast.makeText(this, "Historial vacío", Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(this).setTitle("Historial")
            .setItems(list.map { it.title }.toTypedArray()) { _, i -> loadInputUrl(list[i].url) }
            .setNeutralButton("Borrar todo") { _, _ -> storage.clearHistory() }.show()
    }

    override fun onPause() {
        super.onPause()
        tabManager.tabs.forEach { if (!it.isLocked) it.webView?.onPause() }
    }

    override fun onResume() {
        super.onResume()
        tabManager.tabs.forEach { it.webView?.onResume() }
    }

    override fun onDestroy() {
        voiceInjector.destroy()
        tabManager.tabs.forEach { tabManager.destroyWebView(it) }
        super.onDestroy()
    }
}
