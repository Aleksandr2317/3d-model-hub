package com.example.modelhub3d

import android.net.Uri
import android.util.Base64
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun StlViewerScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var fileName by remember { mutableStateOf("Файл не выбран") }
    var isLoading by remember { mutableStateOf(false) }
    var wireframeEnabled by remember { mutableStateOf(false) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                isLoading = true
                fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "model.stl"
                val base64 = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val bytes = input.readBytes()
                        Base64.encodeToString(bytes, Base64.NO_WRAP)
                    }
                }
                isLoading = false
                if (!base64.isNullOrEmpty()) {
                    webViewRef?.evaluateJavascript("window.loadSTLFromBase64('$base64');", null)
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Surface(tonalElevation = 2.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(onClick = { filePicker.launch(arrayOf("*/*")) }) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Открыть STL")
                }

                OutlinedIconButton(
                    onClick = {
                        wireframeEnabled = !wireframeEnabled
                        webViewRef?.evaluateJavascript("window.setWireframe($wireframeEnabled);", null)
                    }
                ) {
                    Icon(Icons.Default.GridOn, contentDescription = "Сетка")
                }

                Text(
                    text = fileName,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                        webViewClient = WebViewClient()
                        loadDataWithBaseURL(
                            "https://localhost/",
                            STL_VIEWER_HTML,
                            "text/html",
                            "UTF-8",
                            null
                        )
                        webViewRef = this
                    }
                }
            )

            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            }
        }
    }
}

private const val STL_VIEWER_HTML = """
<!DOCTYPE html>
<html lang="ru">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0, user-scalable=no">
<style>
  html, body { margin: 0; padding: 0; width: 100%; height: 100%; overflow: hidden; background: #14171c; }
  canvas { display: block; width: 100%; height: 100%; }
  #hint {
    position: absolute; bottom: 16px; left: 50%; transform: translateX(-50%);
    color: #9aa4b2; font-family: sans-serif; font-size: 13px; pointer-events: none;
    background: rgba(0,0,0,0.45); padding: 6px 12px; border-radius: 16px;
  }
</style>
<script type="importmap">
{
  "imports": {
    "three": "https://unpkg.com/three@0.160.0/build/three.module.js",
    "three/addons/": "https://unpkg.com/three@0.160.0/examples/jsm/"
  }
}
</script>
</head>
<body>
<div id="hint">Выберите .STL файл из папки Download/3DModels</div>
<script type="module">
  import * as THREE from 'three';
  import { OrbitControls } from 'three/addons/controls/OrbitControls.js';
  import { STLLoader } from 'three/addons/loaders/STLLoader.js';

  const scene = new THREE.Scene();
  scene.background = new THREE.Color(0x14171c);

  const camera = new THREE.PerspectiveCamera(45, window.innerWidth / window.innerHeight, 0.1, 2000);
  camera.position.set(70, 70, 70);

  const renderer = new THREE.WebGLRenderer({ antialias: true });
  renderer.setSize(window.innerWidth, window.innerHeight);
  renderer.setPixelRatio(window.devicePixelRatio);
  document.body.appendChild(renderer.domElement);

  const controls = new OrbitControls(camera, renderer.domElement);
  controls.enableDamping = true;

  const grid = new THREE.GridHelper(120, 24, 0x3b4252, 0x252a34);
  scene.add(grid);

  scene.add(new THREE.AmbientLight(0xffffff, 0.65));
  const dirLight1 = new THREE.DirectionalLight(0xffffff, 0.9);
  dirLight1.position.set(60, 100, 80);
  scene.add(dirLight1);

  const dirLight2 = new THREE.DirectionalLight(0x88aaff, 0.45);
  dirLight2.position.set(-60, -40, -60);
  scene.add(dirLight2);

  let currentMesh = null;
  let wireframeState = false;
  const loader = new STLLoader();

  window.setWireframe = (enabled) => {
    wireframeState = enabled;
    if (currentMesh) currentMesh.material.wireframe = enabled;
  };

  window.loadSTLFromBase64 = (base64) => {
    const binary = atob(base64);
    const len = binary.length;
    const bytes = new Uint8Array(len);
    for (let i = 0; i < len; i++) bytes[i] = binary.charCodeAt(i);

    const geometry = loader.parse(bytes.buffer);
    geometry.computeVertexNormals();
    geometry.computeBoundingBox();

    if (currentMesh) {
      scene.remove(currentMesh);
      currentMesh.geometry.dispose();
      currentMesh.material.dispose();
    }

    const bbox = geometry.boundingBox;
    const size = new THREE.Vector3();
    bbox.getSize(size);
    const maxDim = Math.max(size.x, size.y, size.z) || 1;
    const scale = 55 / maxDim;

    const center = new THREE.Vector3();
    bbox.getCenter(center);
    geometry.translate(-center.x, -bbox.min.y, -center.z);
    geometry.scale(scale, scale, scale);

    const material = new THREE.MeshStandardMaterial({
      color: 0xff7f50,
      roughness: 0.38,
      metalness: 0.12,
      wireframe: wireframeState
    });

    currentMesh = new THREE.Mesh(geometry, material);
    scene.add(currentMesh);
    controls.target.set(0, (size.y * scale) / 2, 0);
    camera.position.set(65, 55, 65);
    controls.update();
    document.getElementById('hint').style.display = 'none';
  };

  window.addEventListener('resize', () => {
    camera.aspect = window.innerWidth / window.innerHeight;
    camera.updateProjectionMatrix();
    renderer.setSize(window.innerWidth, window.innerHeight);
  });

  function animate() {
    requestAnimationFrame(animate);
    controls.update();
    renderer.render(scene, camera);
  }
  animate();
</script>
</body>
</html>
"""
