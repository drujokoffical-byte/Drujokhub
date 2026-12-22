package com.drujok.hub

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import android.os.Bundle
import android.os.Environment
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

const val DEFAULT_OWNER = "drujokoffical-byte"
const val APP_VERSION = "1.3.3"

data class HubRelease(
    val repoName: String,
    val description: String,
    val latestTag: String,
    val publishedAt: String,
    val releaseNotes: String,
    val apkName: String?,
    val apkUrl: String?,
    val apkSizeMb: String?,
    val htmlUrl: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val context = LocalContext.current
            val prefs = remember { context.getSharedPreferences("drujokhub_prefs", Context.MODE_PRIVATE) }
            var isDark by remember { mutableStateOf(prefs.getBoolean("dark", true)) }

            val scheme = if (isDark) {
                darkColorScheme(
                    background = Color(0xFF000000),
                    surface = Color(0xFF111111),
                    surfaceVariant = Color(0xFF1C1C1C),
                    primary = Color(0xFFFFFFFF),
                    onPrimary = Color(0xFF000000),
                    onBackground = Color(0xFFFFFFFF),
                    onSurface = Color(0xFFFFFFFF)
                )
            } else {
                lightColorScheme(
                    background = Color(0xFFFFFFFF),
                    surface = Color(0xFFF5F5F5),
                    surfaceVariant = Color(0xFFECECEC),
                    primary = Color(0xFF000000),
                    onPrimary = Color(0xFFFFFFFF),
                    onBackground = Color(0xFF000000),
                    onSurface = Color(0xFF000000)
                )
            }

            MaterialTheme(colorScheme = scheme) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    DrujokHubScreen(
                        isDark = isDark,
                        onToggleTheme = {
                            isDark = !isDark
                            prefs.edit().putBoolean("dark", isDark).apply()
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DrujokHubScreen(isDark: Boolean, onToggleTheme: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("drujokhub_prefs", Context.MODE_PRIVATE) }

    var protectMyProfile by remember { mutableStateOf(prefs.getBoolean("protect_mine", true)) }
    var protectOthers by remember { mutableStateOf(prefs.getBoolean("protect_others", false)) }
    var myProfileRemoved by remember { mutableStateOf(prefs.getBoolean("mine_removed", false)) }
    var devMenuUnlocked by remember { mutableStateOf(prefs.getBoolean("dev_unlocked", false)) }
    var tokenInput by remember { mutableStateOf(prefs.getString("gh_token", "") ?: "") }
    var showToken by remember { mutableStateOf(false) }
    LaunchedEffect(tokenInput) { githubToken = tokenInput.trim() }
    var versionClicks by remember { mutableStateOf(0) }

    fun loadAccounts(): List<String> {
        val raw = prefs.getString("accounts", "[]") ?: "[]"
        val extra = runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.getString(it) }
        }.getOrDefault(emptyList())
        val base = if (myProfileRemoved && !protectMyProfile) emptyList() else listOf(DEFAULT_OWNER)
        return (base + extra).distinct()
    }

    var accounts by remember { mutableStateOf(loadAccounts()) }
    var activeAccount by remember { mutableStateOf(accounts.firstOrNull() ?: DEFAULT_OWNER) }
    var releases by remember { mutableStateOf<List<HubRelease>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    var showAddDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var newAccountInput by remember { mutableStateOf("") }
    var selectedRelease by remember { mutableStateOf<HubRelease?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var selfUpdate by remember { mutableStateOf<HubRelease?>(null) }
    LaunchedEffect(Unit) { selfUpdate = checkSelfUpdate() }
    var onlyApk by remember { mutableStateOf(false) }
    var sortByName by remember { mutableStateOf(false) }

    fun saveExtraAccounts(list: List<String>) {
        val extra = list.filter { it != DEFAULT_OWNER }
        val arr = JSONArray()
        extra.forEach { arr.put(it) }
        prefs.edit().putString("accounts", arr.toString()).apply()
    }

    fun refresh(owner: String) {
        if (owner.isBlank()) {
            releases = emptyList()
            return
        }
        scope.launch {
            isLoading = true
            errorMsg = null
            try {
                releases = fetchOwnerReleases(owner)
            } catch (e: Exception) {
                errorMsg = "Ошибка загрузки: ${e.message}"
                releases = emptyList()
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(activeAccount) { refresh(activeAccount) }

    if (showSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            title = { Text("Настройки") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Тёмная тема")
                        Switch(checked = isDark, onCheckedChange = { onToggleTheme() })
                    }
                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = {
                            tokenInput = it
                            githubToken = it.trim()
                            prefs.edit().putString("gh_token", it.trim()).apply()
                        },
                        label = { Text("GitHub Token (необязательно)") },
                        placeholder = { Text("ghp_... — 5000 запросов/ч") },
                        visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showToken = !showToken }) {
                                Icon(
                                    if (showToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (showToken) "Скрыть" else "Показать"
                                )
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    HorizontalDivider()
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth().clickable {
                            if (!devMenuUnlocked) {
                                versionClicks++
                                val left = 5 - versionClicks
                                if (left <= 0) {
                                    devMenuUnlocked = true
                                    prefs.edit().putBoolean("dev_unlocked", true).apply()
                                    Toast.makeText(context, "Меню разработчика открыто!", Toast.LENGTH_SHORT).show()
                                } else if (left <= 3) {
                                    Toast.makeText(context, "Осталось нажатий: $left", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text("Версия приложения: $APP_VERSION", fontWeight = FontWeight.SemiBold)
                            Text(
                                if (devMenuUnlocked) "Режим разработчика активен" else "DrujokHub • drujok",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }

                    if (devMenuUnlocked) {
                        HorizontalDivider()
                        Text("Меню разработчика", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Защита официального профиля", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = protectMyProfile, onCheckedChange = {
                                protectMyProfile = it
                                prefs.edit().putBoolean("protect_mine", it).apply()
                                if (it && myProfileRemoved) {
                                    myProfileRemoved = false
                                    prefs.edit().putBoolean("mine_removed", false).apply()
                                    accounts = (listOf(DEFAULT_OWNER) + accounts).distinct()
                                    activeAccount = DEFAULT_OWNER
                                }
                            })
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Защита для других аккаунтов", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = protectOthers, onCheckedChange = {
                                protectOthers = it
                                prefs.edit().putBoolean("protect_others", it).apply()
                            })
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                enabled = !protectMyProfile && !myProfileRemoved,
                                onClick = {
                                    myProfileRemoved = true
                                    prefs.edit().putBoolean("mine_removed", true).apply()
                                    accounts = accounts.filter { it != DEFAULT_OWNER }
                                    activeAccount = accounts.firstOrNull() ?: ""
                                    Toast.makeText(context, "Официальный профиль удалён из хаба", Toast.LENGTH_SHORT).show()
                                }
                            ) { Text("Удалить оф.", maxLines = 1) }
                            Button(
                                modifier = Modifier.weight(1f),
                                enabled = myProfileRemoved,
                                onClick = {
                                    myProfileRemoved = false
                                    prefs.edit().putBoolean("mine_removed", false).apply()
                                    accounts = (listOf(DEFAULT_OWNER) + accounts).distinct()
                                    activeAccount = DEFAULT_OWNER
                                    Toast.makeText(context, "Официальный профиль восстановлен", Toast.LENGTH_SHORT).show()
                                }
                            ) { Text("Восстановить", maxLines = 1) }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSettingsDialog = false }) { Text("Закрыть") }
            }
        )
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Добавить аккаунт GitHub") },
            text = {
                OutlinedTextField(
                    value = newAccountInput,
                    onValueChange = { newAccountInput = it },
                    placeholder = { Text("https://github.com/user или логин") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val cleaned = extractUsername(newAccountInput)
                    if (cleaned.isNotEmpty()) {
                        if (!accounts.contains(cleaned)) {
                            accounts = accounts + cleaned
                            saveExtraAccounts(accounts)
                        }
                        activeAccount = cleaned
                        newAccountInput = ""
                        showAddDialog = false
                    }
                }) { Text("Добавить") }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Отмена") }
            }
        )
    }

    selectedRelease?.let { item ->
        var oldReleases by remember(item.repoName) { mutableStateOf<List<HubRelease>>(emptyList()) }
        var loadingOld by remember(item.repoName) { mutableStateOf(true) }
        LaunchedEffect(item.repoName, activeAccount) {
            loadingOld = true
            oldReleases = fetchAllReleases(activeAccount, item.repoName)
            loadingOld = false
        }
        AlertDialog(
            onDismissRequest = { selectedRelease = null },
            title = { Text("${item.repoName} • ${item.latestTag}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(item.description, style = MaterialTheme.typography.bodyMedium)
                    if (item.publishedAt.isNotEmpty()) Text("Обновлено: ${item.publishedAt}", style = MaterialTheme.typography.labelSmall)
                    if (item.releaseNotes.isNotEmpty()) Text(item.releaseNotes.take(400), style = MaterialTheme.typography.bodySmall)
                    if (item.apkName != null) Text("Файл: ${item.apkName} (${item.apkSizeMb ?: "?"} МБ)", fontWeight = FontWeight.SemiBold)
                    else Text("В этом репозитории пока нет APK-релиза", style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                    Text("Все версии (включая старые)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    when {
                        loadingOld -> CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        oldReleases.isEmpty() -> Text("Других релизов нет", style = MaterialTheme.typography.bodySmall)
                        else -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            oldReleases.take(6).forEach { rel ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(rel.latestTag, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                        if (rel.publishedAt.isNotEmpty()) {
                                            Text(
                                                "${rel.publishedAt}${if (rel.apkSizeMb != null) " • ${rel.apkSizeMb} МБ" else ""}",
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                    }
                                    if (rel.apkUrl != null) {
                                        TextButton(
                                            onClick = { downloadApk(context, rel.apkName ?: "${item.repoName}-${rel.latestTag}.apk", rel.apkUrl) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) { Text("Скачать") }
                                    } else {
                                        TextButton(
                                            onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(rel.htmlUrl))) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) { Text("GitHub") }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (item.apkUrl != null) {
                    Button(onClick = {
                        downloadApk(context, item.apkName ?: "${item.repoName}.apk", item.apkUrl)
                        selectedRelease = null
                    }) { Text("Скачать и установить") }
                } else {
                    Button(onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.htmlUrl)))
                        selectedRelease = null
                    }) { Text("Открыть GitHub") }
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("url", item.apkUrl ?: item.htmlUrl))
                        Toast.makeText(context, "Ссылка скопирована", Toast.LENGTH_SHORT).show()
                    }) { Text("Копировать") }
                    TextButton(onClick = { selectedRelease = null }) { Text("Закрыть") }
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("DrujokHub", fontWeight = FontWeight.Bold)
                        Text(
                            when {
                                activeAccount.isBlank() -> "Нет активного аккаунта"
                                activeAccount == DEFAULT_OWNER -> "Официальный • $activeAccount"
                                else -> "Аккаунт • $activeAccount"
                            },
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { refresh(activeAccount) }) { Icon(Icons.Rounded.Refresh, "Обновить") }
                    IconButton(onClick = { showAddDialog = true }) { Icon(Icons.Rounded.PersonAdd, "Добавить аккаунт") }
                    IconButton(onClick = { showSettingsDialog = true }) { Icon(Icons.Rounded.Settings, "Настройки") }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(accounts) { acc ->
                    val isMine = acc == DEFAULT_OWNER
                    val canRemove = if (isMine) !protectMyProfile else !protectOthers
                    FilterChip(
                        selected = activeAccount == acc,
                        onClick = { activeAccount = acc },
                        label = { Text(if (isMine) "Официальный ($acc)" else acc) },
                        leadingIcon = if ((isMine && protectMyProfile) || (!isMine && protectOthers)) {
                            { Icon(Icons.Rounded.Verified, null, modifier = Modifier.size(16.dp)) }
                        } else null,
                        trailingIcon = if (canRemove) {
                            {
                                Icon(
                                    Icons.Rounded.Close, "Удалить",
                                    modifier = Modifier.size(16.dp).clickable {
                                        if (isMine) {
                                            myProfileRemoved = true
                                            prefs.edit().putBoolean("mine_removed", true).apply()
                                        }
                                        accounts = accounts.filter { it != acc }
                                        saveExtraAccounts(accounts)
                                        if (activeAccount == acc) activeAccount = accounts.firstOrNull() ?: ""
                                    }
                                )
                            }
                        } else null
                    )
                }
            }
            selfUpdate?.let { upd ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Доступно обновление ${upd.latestTag}", fontWeight = FontWeight.Bold)
                            Text("Текущая версия: $APP_VERSION", style = MaterialTheme.typography.labelSmall)
                        }
                        Button(onClick = {
                            if (upd.apkUrl != null) downloadApk(context, upd.apkName ?: "DrujokHub.apk", upd.apkUrl)
                        }) { Text("Обновить") }
                    }
                }
            }
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Поиск приложений...") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    { IconButton(onClick = { searchQuery = "" }) { Icon(Icons.Rounded.Close, "Очистить") } }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            )
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = onlyApk,
                        onClick = { onlyApk = !onlyApk },
                        label = { Text("Только APK") },
                        leadingIcon = { Icon(Icons.Rounded.Android, null, modifier = Modifier.size(16.dp)) }
                    )
                }
                item {
                    FilterChip(
                        selected = sortByName,
                        onClick = { sortByName = !sortByName },
                        label = { Text(if (sortByName) "А–Я" else "По дате") },
                        leadingIcon = { Icon(Icons.Rounded.Sort, null, modifier = Modifier.size(16.dp)) }
                    )
                }
                item {
                    val apkCount = releases.count { it.apkUrl != null }
                    AssistChip(onClick = {}, label = { Text("Всего: ${releases.size} • APK: $apkCount") })
                }
            }
            Box(Modifier.fillMaxSize()) {
                when {
                    isLoading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    errorMsg != null -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(errorMsg!!, color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { refresh(activeAccount) }) { Text("Повторить") }
                    }
                    else -> {
                        val filtered = releases
                            .filter { (!onlyApk || it.apkUrl != null) && (searchQuery.isBlank() || it.repoName.contains(searchQuery, true) || it.description.contains(searchQuery, true)) }
                            .let { if (sortByName) it.sortedBy { r -> r.repoName.lowercase() } else it }
                        if (filtered.isEmpty()) {
                            Text("Ничего не найдено", Modifier.align(Alignment.Center))
                        } else {
                            LazyVerticalGrid(
                        columns = GridCells.Fixed(2), contentPadding = PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filtered, key = { it.repoName }) { item ->
                            AppTile(
                                item = item, onOpen = { selectedRelease = item },
                                onDownload = {
                                    if (item.apkUrl != null) downloadApk(context, item.apkName ?: "${item.repoName}.apk", item.apkUrl)
                                    else context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.htmlUrl)))
                                }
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

@Composable
fun AppTile(item: HubRelease, onOpen: () -> Unit, onDownload: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
        shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Icon(if (item.apkUrl != null) Icons.Rounded.Android else Icons.Rounded.Code, null, modifier = Modifier.size(28.dp))
                Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Text(item.latestTag, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp), maxLines = 1)
                }
            }
            Text(item.repoName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(item.description.ifBlank { "Репозиторий GitHub" }, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.heightIn(min = 34.dp))
            Button(onClick = onDownload, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                Icon(if (item.apkUrl != null) Icons.Rounded.Download else Icons.Rounded.OpenInNew, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (item.apkUrl != null) "Скачать" else "Открыть", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

private fun extractUsername(input: String): String =
    input.trim().removePrefix("https://github.com/").removePrefix("http://github.com/").removePrefix("github.com/").substringBefore("/").trim()

private fun installApk(context: Context, file: File) {
    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(context, "Разрешите установку из DrujokHub", Toast.LENGTH_LONG).show()
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            )
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (e: Exception) {
        Toast.makeText(context, "Ошибка установки: ${e.message}", Toast.LENGTH_LONG).show()
    }
}

private fun downloadApk(context: Context, fileName: String, url: String) {
    try {
        val outFile = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), fileName)
        if (outFile.exists()) outFile.delete()

        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val req = DownloadManager.Request(Uri.parse(url))
            .setTitle(fileName)
            .setDescription("Загрузка и установка из DrujokHub")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, fileName)
        val downloadId = dm.enqueue(req)
        Toast.makeText(context, "Скачиваю $fileName...", Toast.LENGTH_SHORT).show()

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val id = intent?.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L) ?: -1L
                if (id == downloadId) {
                    try { context.unregisterReceiver(this) } catch (_: Exception) {}
                    if (outFile.exists()) installApk(context, outFile)
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), Context.RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(receiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE))
        }
    } catch (e: Exception) {
        Toast.makeText(context, "Ошибка: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}

private fun isNewerVersion(latestTag: String, current: String): Boolean {
    val cleanLatest = latestTag.trimStart('v', 'V').split("-")[0]
    val cleanCurrent = current.trimStart('v', 'V').split("-")[0]
    val lParts = cleanLatest.split(".").map { it.toIntOrNull() ?: 0 }
    val cParts = cleanCurrent.split(".").map { it.toIntOrNull() ?: 0 }
    val max = maxOf(lParts.size, cParts.size)
    for (i in 0 until max) {
        val l = lParts.getOrElse(i) { 0 }
        val c = cParts.getOrElse(i) { 0 }
        if (l != c) return l > c
    }
    return false
}

private suspend fun checkSelfUpdate(): HubRelease? = withContext(Dispatchers.IO) {
    try {
        val arr = JSONArray(httpGetJson("https://api.github.com/repos/$DEFAULT_OWNER/Drujokhub/releases?per_page=10"))
        var best: HubRelease? = null
        var bestTag = APP_VERSION
        for (i in 0 until arr.length()) {
            val rel = arr.getJSONObject(i)
            val tag = rel.optString("tag_name", "").ifBlank { rel.optString("name", "") }
            if (tag.isBlank() || !isNewerVersion(tag, bestTag)) continue
            val assets = rel.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                val a = assets.getJSONObject(j)
                val aName = a.optString("name")
                if (aName.endsWith(".apk", ignoreCase = true)) {
                    bestTag = tag
                    best = HubRelease(
                        repoName = "DrujokHub",
                        description = "Доступна новая версия $tag",
                        latestTag = tag,
                        publishedAt = rel.optString("published_at", "").take(10),
                        releaseNotes = rel.optString("body", ""),
                        apkName = aName,
                        apkUrl = a.optString("browser_download_url"),
                        apkSizeMb = "%.1f".format(a.optLong("size", 0L) / (1024.0 * 1024.0)),
                        htmlUrl = rel.optString("html_url")
                    )
                    break
                }
            }
        }
        best
    } catch (_: Exception) { null }
}

var githubToken: String = ""

private suspend fun httpGetJson(urlString: String): String = withContext(Dispatchers.IO) {
    val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
        connectTimeout = 9000; readTimeout = 9000
        setRequestProperty("Accept", "application/vnd.github+json")
        setRequestProperty("User-Agent", "DrujokHub/1.3.2")
        if (githubToken.isNotBlank()) {
            setRequestProperty("Authorization", "Bearer ${githubToken.trim()}")
        }
    }
    try {
        val code = conn.responseCode
        if (code == 403) {
            throw IllegalStateException("Лимит GitHub API (60/ч). Подожди или укажи токен в Настройках.")
        }
        if (code == 404) {
            throw IllegalStateException("Аккаунт или релиз не найден (404).")
        }
        conn.inputStream.bufferedReader().use { it.readText() }
    } finally {
        conn.disconnect()
    }
}

private suspend fun fetchOwnerReleases(owner: String): List<HubRelease> = withContext(Dispatchers.IO) {
    val reposArr = JSONArray(httpGetJson("https://api.github.com/users/$owner/repos?sort=updated&per_page=30"))
    buildList {
        for (i in 0 until reposArr.length()) {
            val repo = reposArr.getJSONObject(i)
            val name = repo.optString("name")
            val desc = repo.optString("description").takeIf { it != "null" } ?: ""
            val htmlUrl = repo.optString("html_url")
            var tag = "нет релиза"; var published = ""; var notes = ""
            var apkName: String? = null; var apkUrl: String? = null; var apkSizeMb: String? = null
            try {
                val arr = JSONArray(httpGetJson("https://api.github.com/repos/$owner/$name/releases?per_page=10"))
                var bestTag = ""
                for (r in 0 until arr.length()) {
                    val rel = arr.getJSONObject(r)
                    val curTag = rel.optString("tag_name", "").ifBlank { rel.optString("name", "") }
                    if (curTag.isBlank()) continue
                    if (bestTag.isBlank() || isNewerVersion(curTag, bestTag)) {
                        var curApkName: String? = null
                        var curApkUrl: String? = null
                        var curApkSize: String? = null
                        val assets = rel.optJSONArray("assets")
                        if (assets != null) {
                            for (j in 0 until assets.length()) {
                                val a = assets.getJSONObject(j)
                                val aName = a.optString("name")
                                if (aName.endsWith(".apk", ignoreCase = true)) {
                                    curApkName = aName
                                    curApkUrl = a.optString("browser_download_url")
                                    curApkSize = "%.1f".format(a.optLong("size", 0L) / (1024.0 * 1024.0))
                                    break
                                }
                            }
                        }
                        if (curApkUrl != null || apkUrl == null) {
                            bestTag = curTag
                            tag = curTag
                            published = rel.optString("published_at", "").take(10)
                            notes = rel.optString("body", "")
                            apkName = curApkName
                            apkUrl = curApkUrl
                            apkSizeMb = curApkSize
                        }
                    }
                }
            } catch (_: Exception) {}
            add(HubRelease(name, desc, tag, published, notes, apkName, apkUrl, apkSizeMb, htmlUrl))
        }
    }
}

private suspend fun fetchAllReleases(owner: String, repo: String): List<HubRelease> = withContext(Dispatchers.IO) {
    try {
        val arr = JSONArray(httpGetJson("https://api.github.com/repos/$owner/$repo/releases?per_page=15"))
        buildList {
            for (i in 0 until arr.length()) {
                val rel = arr.getJSONObject(i)
                val tag = rel.optString("tag_name", "release")
                val published = rel.optString("published_at", "").take(10)
                val notes = rel.optString("body", "")
                val htmlUrl = rel.optString("html_url")
                var apkName: String? = null
                var apkUrl: String? = null
                var apkSizeMb: String? = null
                val assets = rel.optJSONArray("assets")
                if (assets != null) {
                    for (j in 0 until assets.length()) {
                        val a = assets.getJSONObject(j)
                        val aName = a.optString("name")
                        if (aName.endsWith(".apk", ignoreCase = true)) {
                            apkName = aName
                            apkUrl = a.optString("browser_download_url")
                            apkSizeMb = "%.1f".format(a.optLong("size", 0L) / (1024.0 * 1024.0))
                            break
                        }
                    }
                }
                add(HubRelease(repo, "", tag, published, notes, apkName, apkUrl, apkSizeMb, htmlUrl))
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}
