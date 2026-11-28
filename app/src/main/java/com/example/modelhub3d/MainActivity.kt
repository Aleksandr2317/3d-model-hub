package com.example.modelhub3d

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    MainApp()
                }
            }
        }
    }
}

@Composable
fun MainApp() {
    val context = LocalContext.current
    var bottomTab by remember { mutableIntStateOf(0) }
    var favorites by remember { mutableStateOf(AppPrefs.getFavorites(context)) }
    var externalOpenUrl by remember { mutableStateOf<String?>(null) }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = bottomTab == 0,
                    onClick = { bottomTab = 0 },
                    icon = { Icon(Icons.Default.Search, contentDescription = null) },
                    label = { Text("Поиск") }
                )
                NavigationBarItem(
                    selected = bottomTab == 1,
                    onClick = {
                        favorites = AppPrefs.getFavorites(context)
                        bottomTab = 1
                    },
                    icon = { Icon(Icons.Default.Favorite, contentDescription = null) },
                    label = { Text("Избранное (${favorites.size})") }
                )
                NavigationBarItem(
                    selected = bottomTab == 2,
                    onClick = { bottomTab = 2 },
                    icon = { Icon(Icons.Default.ViewInAr, contentDescription = null) },
                    label = { Text("3D Просмотр") }
                )
            }
        }
    ) { paddingValues ->
        Box(modifier = Modifier.padding(paddingValues)) {
            when (bottomTab) {
                0 -> SearchHubScreen(
                    favorites = favorites,
                    onToggleFavorite = { item ->
                        favorites = AppPrefs.toggleFavorite(context, item)
                        val saved = favorites.any { it.url == item.url }
                        Toast.makeText(
                            context,
                            if (saved) "Добавлено в избранное" else "Удалено из избранного",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    externalOpenUrl = externalOpenUrl,
                    onConsumedExternalUrl = { externalOpenUrl = null }
                )
                1 -> FavoritesScreen(
                    favorites = favorites,
                    onOpenItem = { item ->
                        externalOpenUrl = item.url
                        bottomTab = 0
                    },
                    onRemoveItem = { url ->
                        favorites = AppPrefs.removeFavorite(context, url)
                    }
                )
                else -> StlViewerScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchHubScreen(
    favorites: List<FavoriteItem>,
    onToggleFavorite: (FavoriteItem) -> Unit,
    externalOpenUrl: String?,
    onConsumedExternalUrl: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    var rawQuery by remember { mutableStateOf("") }
    var englishQuery by remember { mutableStateOf("") }
    var isTranslating by remember { mutableStateOf(false) }

    var selectedPlatform by remember { mutableStateOf(ModelPlatform.PRINTABLES) }
    var webPageUrl by remember { mutableStateOf(ModelPlatform.PRINTABLES.buildSearchUrl("")) }
    var webPageTitle by remember { mutableStateOf("Printables") }
    var reloadTrigger by remember { mutableIntStateOf(0) }

    // Опциональный токен Thingiverse
    var savedToken by remember { mutableStateOf(AppPrefs.getThingiverseToken(context)) }
    var showTokenDialog by remember { mutableStateOf(false) }
    var tokenDraft by remember { mutableStateOf(savedToken) }

    var thingModels by remember { mutableStateOf<List<ThingModel>>(emptyList()) }
    var isLoadingModels by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var activeModel by remember { mutableStateOf<ThingModel?>(null) }
    var activeFiles by remember { mutableStateOf<List<ThingFile>>(emptyList()) }
    var isLoadingFiles by remember { mutableStateOf(false) }

    LaunchedEffect(externalOpenUrl) {
        if (!externalOpenUrl.isNullOrBlank()) {
            val matchedPlatform = ModelPlatform.entries.firstOrNull {
                externalOpenUrl.contains(it.name.lowercase())
            } ?: ModelPlatform.PRINTABLES
            selectedPlatform = matchedPlatform
            webPageUrl = externalOpenUrl
            reloadTrigger++
            onConsumedExternalUrl()
        }
    }

    fun executeSearch(input: String) {
        focusManager.clearFocus()
        scope.launch {
            isTranslating = true
            val translated = TranslatorRepository.translateRuToEn(input)
            englishQuery = translated
            isTranslating = false

            if (selectedPlatform == ModelPlatform.THINGIVERSE && savedToken.isNotBlank()) {
                isLoadingModels = true
                errorMessage = null
                ThingiverseRepository.searchModels(savedToken, translated)
                    .onSuccess { thingModels = it }
                    .onFailure { errorMessage = it.message }
                isLoadingModels = false
            } else {
                webPageUrl = selectedPlatform.buildSearchUrl(translated)
                reloadTrigger++
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Строка поиска + кнопка токена
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = rawQuery,
                onValueChange = { rawQuery = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Поиск (напр. держатель катушки)") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (rawQuery.isNotEmpty()) {
                            IconButton(onClick = {
                                rawQuery = ""
                                englishQuery = ""
                            }) {
                                Icon(Icons.Default.Clear, contentDescription = "Очистить")
                            }
                        }
                        IconButton(onClick = { executeSearch(rawQuery) }) {
                            Icon(Icons.Default.ArrowForward, contentDescription = "Найти")
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { executeSearch(rawQuery) })
            )

            IconButton(onClick = {
                tokenDraft = savedToken
                showTokenDialog = true
            }) {
                Icon(Icons.Default.Key, contentDescription = "API Токен Thingiverse")
            }
        }

        // Индикатор перевода
        if (isTranslating) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Перевод запроса RU → EN...", style = MaterialTheme.typography.labelMedium)
            }
        } else if (englishQuery.isNotBlank() && englishQuery.lowercase() != rawQuery.trim().lowercase()) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.Translate,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Запрос EN: $englishQuery",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        // Вкладки сайтов
        ScrollableTabRow(
            selectedTabIndex = ModelPlatform.entries.indexOf(selectedPlatform),
            edgePadding = 8.dp
        ) {
            ModelPlatform.entries.forEach { platform ->
                Tab(
                    selected = selectedPlatform == platform,
                    onClick = {
                        selectedPlatform = platform
                        if (platform == ModelPlatform.THINGIVERSE && savedToken.isNotBlank()) {
                            executeSearch(rawQuery)
                        } else {
                            webPageUrl = platform.buildSearchUrl(englishQuery)
                            reloadTrigger++
                        }
                    },
                    text = { Text(platform.title) }
                )
            }
        }

        // Нативный режим Thingiverse (только если введён API токен), иначе — полноценный WebView
        if (selectedPlatform == ModelPlatform.THINGIVERSE && savedToken.isNotBlank()) {
            Box(modifier = Modifier.fillMaxSize()) {
                when {
                    isLoadingModels -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                    errorMessage != null -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center).padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(errorMessage ?: "Ошибка", color = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.height(10.dp))
                            Button(onClick = { executeSearch(rawQuery) }) { Text("Повторить") }
                        }
                    }
                    else -> {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            contentPadding = PaddingValues(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(thingModels, key = { it.id }) { model ->
                                val isFav = favorites.any { it.url == model.publicUrl }
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            activeModel = model
                                            activeFiles = emptyList()
                                            scope.launch {
                                                isLoadingFiles = true
                                                ThingiverseRepository
                                                    .getModelFiles(savedToken, model.id)
                                                    .onSuccess { activeFiles = it }
                                                isLoadingFiles = false
                                            }
                                        }
                                ) {
                                    Column {
                                        AsyncImage(
                                            model = model.thumbnail,
                                            contentDescription = model.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxWidth().height(130.dp)
                                        )
                                        Column(modifier = Modifier.padding(8.dp)) {
                                            Text(
                                                text = model.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "♥ ${model.likeCount}",
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                                IconButton(
                                                    modifier = Modifier.size(28.dp),
                                                    onClick = {
                                                        onToggleFavorite(
                                                            FavoriteItem(
                                                                url = model.publicUrl,
                                                                title = model.name,
                                                                platform = "Thingiverse"
                                                            )
                                                        )
                                                    }
                                                ) {
                                                    Icon(
                                                        imageVector = if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                                        contentDescription = "В избранное",
                                                        tint = if (isFav) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Панель действий текущей страницы: добавить в избранное или открыть во внешнем браузере
            val isCurrentFav = favorites.any { it.url == webPageUrl }
            Surface(tonalElevation = 3.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = webPageTitle.ifBlank { selectedPlatform.title },
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    FilledTonalButton(
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        onClick = {
                            onToggleFavorite(
                                FavoriteItem(
                                    url = webPageUrl,
                                    title = webPageTitle.ifBlank { "${selectedPlatform.title}: $englishQuery" },
                                    platform = selectedPlatform.title
                                )
                            )
                        }
                    ) {
                        Icon(
                            imageVector = if (isCurrentFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (isCurrentFav) "В избранном" else "В избранное", style = MaterialTheme.typography.labelMedium)
                    }

                    IconButton(
                        modifier = Modifier.size(32.dp),
                        onClick = {
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(webPageUrl)))
                            } catch (_: Exception) { }
                        }
                    ) {
                        Icon(Icons.Default.OpenInBrowser, contentDescription = "Открыть в Chrome", modifier = Modifier.size(18.dp))
                    }
                }
            }

            PlatformWebView(
                url = webPageUrl,
                reloadTrigger = reloadTrigger,
                onPageChanged = { currentUrl, currentTitle ->
                    webPageUrl = currentUrl
                    if (!currentTitle.isNullOrBlank()) {
                        webPageTitle = currentTitle
                    }
                }
            )
        }
    }

    // Диалог ввода токена Thingiverse
    if (showTokenDialog) {
        AlertDialog(
            onDismissRequest = { showTokenDialog = false },
            title = { Text("API Токен Thingiverse") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Необязательно: без токена Thingiverse работает как обычный сайт. С токеном с thingiverse.com/apps/create открываются карточки прямого скачивания.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = tokenDraft,
                        onValueChange = { tokenDraft = it },
                        placeholder = { Text("Вставьте App Token") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    AppPrefs.setThingiverseToken(context, tokenDraft)
                    savedToken = tokenDraft.trim()
                    showTokenDialog = false
                    if (selectedPlatform == ModelPlatform.THINGIVERSE) {
                        executeSearch(rawQuery)
                    }
                }) {
                    Text("Сохранить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTokenDialog = false }) {
                    Text("Отмена")
                }
            }
        )
    }

    // Шторка файлов Thingiverse API
    if (activeModel != null) {
        ModalBottomSheet(onDismissRequest = { activeModel = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = activeModel!!.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(12.dp))

                if (isLoadingFiles) {
                    Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else if (activeFiles.isEmpty()) {
                    Text("Файлы не найдены.")
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(activeFiles) { file ->
                            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(file.name, style = MaterialTheme.typography.bodyMedium)
                                        if (file.sizeFormatted.isNotEmpty()) {
                                            Text(file.sizeFormatted, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            DownloadHelper.enqueueDownload(
                                                context = context,
                                                url = file.downloadUrl,
                                                suggestedFileName = file.name
                                            )
                                        }
                                    ) {
                                        Icon(Icons.Default.Download, contentDescription = null)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Скачать")
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
fun FavoritesScreen(
    favorites: List<FavoriteItem>,
    onOpenItem: (FavoriteItem) -> Unit,
    onRemoveItem: (String) -> Unit
) {
    if (favorites.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                text = "Избранное пока пусто.\nОткройте любую модель во вкладке «Поиск» и нажмите «В избранное».",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(favorites, key = { it.url }) { item ->
                OutlinedCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenItem(item) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = item.platform,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = { onRemoveItem(item.url) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Удалить")
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PlatformWebView(
    url: String,
    reloadTrigger: Int,
    onPageChanged: (String, String?) -> Unit
) {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var lastTrigger by remember { mutableIntStateOf(-1) }

    BackHandler(enabled = canGoBack) {
        webView?.goBack()
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).apply {
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    loadWithOverviewMode = true
                    useWideViewPort = true
                    setSupportMultipleWindows(false)
                    javaScriptCanOpenWindowsAutomatically = true
                    cacheMode = WebSettings.LOAD_DEFAULT
                    userAgentString =
                        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                }

                addJavascriptInterface(BlobDownloadBridge(ctx), "AndroidBlobBridge")

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val target = request?.url?.toString() ?: return false
                        if (target.startsWith("http://") || target.startsWith("https://")) {
                            return false
                        }
                        return try {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                            true
                        } catch (_: Exception) {
                            true
                        }
                    }

                    override fun doUpdateVisitedHistory(view: WebView?, currentUrl: String?, isReload: Boolean) {
                        canGoBack = view?.canGoBack() == true
                        if (!currentUrl.isNullOrBlank()) {
                            onPageChanged(currentUrl, view?.title)
                        }
                    }

                    override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                        super.onPageFinished(view, finishedUrl)
                        if (!finishedUrl.isNullOrBlank()) {
                            onPageChanged(finishedUrl, view?.title)
                        }
                        // Перехват blob-скачиваний и закрытие блокирующих cookie-оверлеев
                        view?.evaluateJavascript(
                            """
                            (function() {
                              if (!window.__blobHooked) {
                                window.__blobHooked = true;
                                const origCreate = URL.createObjectURL;
                                URL.createObjectURL = function(obj) {
                                  window.__lastBlob = obj;
                                  return origCreate.apply(this, arguments);
                                };
                              }
                              const acceptBtn = document.querySelector('#CybotCookiebotDialogBodyLevelButtonLevelOptinAllowAll, #CybotCookiebotDialogBodyButtonAccept, button[data-testid="cookie-accept-all"]');
                              if (acceptBtn) acceptBtn.click();
                            })();
                            """.trimIndent(),
                            null
                        )
                    }
                }

                webChromeClient = object : WebChromeClient() {
                    override fun onReceivedTitle(view: WebView?, title: String?) {
                        val cur = view?.url
                        if (!cur.isNullOrBlank()) {
                            onPageChanged(cur, title)
                        }
                    }
                }

                setDownloadListener { downloadUrl, userAgent, contentDisposition, mimeType, _ ->
                    if (downloadUrl.startsWith("blob:")) {
                        val safeName = URLUtil.guessFileName(downloadUrl, contentDisposition, mimeType)
                        val safeMime = mimeType ?: "application/octet-stream"
                        evaluateJavascript(
                            """
                            (async function() {
                              try {
                                const res = await fetch('$downloadUrl');
                                const blob = await res.blob();
                                const reader = new FileReader();
                                reader.onloadend = function() {
                                  AndroidBlobBridge.saveBlobBase64(reader.result, '$safeMime', '$safeName');
                                };
                                reader.readAsDataURL(blob);
                              } catch (e) {
                                if (window.__lastBlob) {
                                  const reader2 = new FileReader();
                                  reader2.onloadend = function() {
                                    AndroidBlobBridge.saveBlobBase64(reader2.result, '$safeMime', '$safeName');
                                  };
                                  reader2.readAsDataURL(window.__lastBlob);
                                }
                              }
                            })();
                            """.trimIndent(),
                            null
                        )
                    } else {
                        DownloadHelper.enqueueDownload(
                            context = context,
                            url = downloadUrl,
                            contentDisposition = contentDisposition,
                            mimeType = mimeType,
                            userAgent = userAgent
                        )
                    }
                }

                lastTrigger = reloadTrigger
                loadUrl(url)
                webView = this
            }
        },
        update = { view ->
            if (reloadTrigger != lastTrigger) {
                lastTrigger = reloadTrigger
                view.loadUrl(url)
            }
        }
    )
}
