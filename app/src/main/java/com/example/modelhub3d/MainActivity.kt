package com.example.modelhub3d

import android.annotation.SuppressLint
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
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
    var bottomTab by remember { mutableIntStateOf(0) }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = bottomTab == 0,
                    onClick = { bottomTab = 0 },
                    icon = { Icon(Icons.Default.Search, contentDescription = null) },
                    label = { Text("Поиск моделей") }
                )
                NavigationBarItem(
                    selected = bottomTab == 1,
                    onClick = { bottomTab = 1 },
                    icon = { Icon(Icons.Default.ViewInAr, contentDescription = null) },
                    label = { Text("3D Просмотр") }
                )
            }
        }
    ) { paddingValues ->
        Box(modifier = Modifier.padding(paddingValues)) {
            if (bottomTab == 0) {
                SearchHubScreen()
            } else {
                StlViewerScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchHubScreen() {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    var rawQuery by remember { mutableStateOf("") }
    var englishQuery by remember { mutableStateOf("") }
    var isTranslating by remember { mutableStateOf(false) }

    var selectedPlatform by remember { mutableStateOf(ModelPlatform.THINGIVERSE) }

    var thingModels by remember { mutableStateOf<List<ThingModel>>(emptyList()) }
    var isLoadingModels by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var activeModel by remember { mutableStateOf<ThingModel?>(null) }
    var activeFiles by remember { mutableStateOf<List<ThingFile>>(emptyList()) }
    var isLoadingFiles by remember { mutableStateOf(false) }

    fun executeSearch(input: String) {
        focusManager.clearFocus()
        scope.launch {
            isTranslating = true
            val translated = TranslatorRepository.translateRuToEn(input)
            englishQuery = translated
            isTranslating = false

            if (selectedPlatform == ModelPlatform.THINGIVERSE) {
                isLoadingModels = true
                errorMessage = null
                ThingiverseRepository.searchModels(translated)
                    .onSuccess { thingModels = it }
                    .onFailure { errorMessage = it.message }
                isLoadingModels = false
            }
        }
    }

    LaunchedEffect(Unit) {
        executeSearch("")
    }

    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = rawQuery,
            onValueChange = { rawQuery = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            placeholder = { Text("Поиск на русском или EN (напр. держатель катушки)") },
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

        if (isTranslating) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Перевод запроса на английский...", style = MaterialTheme.typography.labelMedium)
            }
        } else if (englishQuery.isNotBlank() && englishQuery.lowercase() != rawQuery.trim().lowercase()) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.Translate,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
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

        ScrollableTabRow(
            selectedTabIndex = ModelPlatform.entries.indexOf(selectedPlatform),
            edgePadding = 12.dp
        ) {
            ModelPlatform.entries.forEach { platform ->
                Tab(
                    selected = selectedPlatform == platform,
                    onClick = {
                        selectedPlatform = platform
                        if (platform == ModelPlatform.THINGIVERSE && thingModels.isEmpty()) {
                            executeSearch(rawQuery)
                        }
                    },
                    text = { Text(platform.title) }
                )
            }
        }

        if (selectedPlatform == ModelPlatform.THINGIVERSE) {
            Box(modifier = Modifier.fillMaxSize()) {
                when {
                    isLoadingModels -> {
                        CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                    }
                    errorMessage != null -> {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(errorMessage ?: "Ошибка", color = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = { executeSearch(rawQuery) }) {
                                Text("Повторить")
                            }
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
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            activeModel = model
                                            activeFiles = emptyList()
                                            scope.launch {
                                                isLoadingFiles = true
                                                ThingiverseRepository
                                                    .getModelFiles(model.id)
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
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(135.dp)
                                        )
                                        Column(modifier = Modifier.padding(10.dp)) {
                                            Text(
                                                text = model.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                text = "by ${model.creator} • ♥ ${model.likeCount}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            PlatformWebView(
                url = selectedPlatform.buildSearchUrl(englishQuery)
            )
        }
    }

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
                Text(
                    text = "Автор: ${activeModel!!.creator}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))

                if (isLoadingFiles) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                } else if (activeFiles.isEmpty()) {
                    Text("Файлы не найдены или недоступны через API.")
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(activeFiles) { file ->
                            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(file.name, style = MaterialTheme.typography.bodyMedium)
                                        if (file.sizeFormatted.isNotEmpty()) {
                                            Text(
                                                file.sizeFormatted,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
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

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PlatformWebView(url: String) {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }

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
                    builtInZoomControls = true
                    displayZoomControls = false
                    cacheMode = WebSettings.LOAD_DEFAULT
                }

                webViewClient = object : WebViewClient() {
                    override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                        canGoBack = view?.canGoBack() == true
                    }
                }
                webChromeClient = WebChromeClient()

                setDownloadListener { downloadUrl, userAgent, contentDisposition, mimeType, _ ->
                    DownloadHelper.enqueueDownload(
                        context = context,
                        url = downloadUrl,
                        contentDisposition = contentDisposition,
                        mimeType = mimeType,
                        userAgent = userAgent
                    )
                }

                loadUrl(url)
                webView = this
            }
        },
        update = { view ->
            if (view.url != url) {
                view.loadUrl(url)
            }
        }
    )
}
