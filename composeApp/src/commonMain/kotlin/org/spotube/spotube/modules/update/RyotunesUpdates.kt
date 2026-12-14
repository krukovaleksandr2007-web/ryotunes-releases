package org.spotube.spotube.modules.update

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.koin.compose.koinInject
import org.spotube.spotube.AppBuildInfo
import org.spotube.spotube.core.network.HttpClientFactory
import org.spotube.spotube.modules.settings.SettingsRepository

private const val TEST_HOST = "http://127.0.0.1:39147"

internal data class RyotunesUpdate(val tag: String, val url: String)

internal fun selectRyotunesUpdate(current: String, releases: List<GitHubRelease>, assetRoot: String): RyotunesUpdate? {
    val currentVersion = AppReleaseSelector.parseTag(current) ?: return null
    val offered = releases.mapNotNull { release ->
        val version = AppReleaseSelector.parseTag(release.tagName) ?: return@mapNotNull null
        if (release.draft || version <= currentVersion || currentVersion.preRelease == null && version.preRelease != null)
            return@mapNotNull null
        val checkedTag = release.tagName.takeIf { it.matches(Regex("v?[0-9]+\\.[0-9]+\\.[0-9]+(?:-[a-zA-Z0-9.-]+)?")) }
            ?: return@mapNotNull null
        val file = "Ryotunes-${checkedTag.removePrefix("v")}-arm64.apk"
        val expected = if (assetRoot == TEST_HOST) "$assetRoot/$file" else "$assetRoot/releases/download/$checkedTag/$file"
        release.assets.firstOrNull { it.name == file && it.url == expected } ?: return@mapNotNull null
        version to RyotunesUpdate(checkedTag, expected)
    }
    return offered.maxByOrNull { it.first }?.second
}

internal class RyotunesUpdates(
    private val settings: SettingsRepository,
    client: HttpClientFactory,
) {
    private val http = client.default
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val json = Json { ignoreUnknownKeys = true }
    private var running: Job? = null
    private var dismissedTag: String? = null
    private val sandbox = AppBuildInfo.RYOTUNES_UPDATE_TEST
    private val channel = AppBuildInfo.RYOTUNES_RELEASE_CHANNEL
    private val configured = sandbox || channel.isNotEmpty()
    val update = MutableStateFlow<RyotunesUpdate?>(null)
    val feedback = MutableStateFlow<String?>(null)

    init { if (configured) check(manual = false) }

    fun dismiss() {
        dismissedTag = update.value?.tag
        update.value = null
    }

    fun check(manual: Boolean = true) {
        if (running?.isActive == true) return
        if (!configured) {
            if (manual) feedback.value = "Канал обновлений пока не настроен."
            return
        }
        running = scope.launch {
            if (manual) feedback.value = "Проверяю обновления…"
            try {
                if (!manual && !settings.getCurrentSettings().autoCheckForUpdates) return@launch
                val endpoint = if (sandbox) "$TEST_HOST/releases.json" else "https://api.github.com/repos/$channel/releases?per_page=20"
                val root = if (sandbox) TEST_HOST else "https://github.com/$channel"
                val releases = withTimeout(8_000) {
                    val response = http.get(endpoint)
                    kotlin.check(response.status.value == 200)
                    json.decodeFromString<List<GitHubRelease>>(response.bodyAsText())
                }
                val candidate = selectRyotunesUpdate(AppBuildInfo.VERSION, releases, root)
                if (manual || candidate?.tag != dismissedTag) update.value = candidate
                if (manual) feedback.value = if (candidate == null) "Установлена последняя версия." else "Доступно обновление ${candidate.tag}."
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                if (manual) feedback.value = "Канал обновлений не ответил. Попробуй ещё раз."
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (manual) feedback.value = "Не удалось проверить обновления. Проверь подключение."
            }
        }
    }
}

@Composable
internal fun RyotunesUpdatePrompt() {
    val service = koinInject<RyotunesUpdates>()
    val available by service.update.collectAsStateWithLifecycle()
    val uri = LocalUriHandler.current
    available?.let { release ->
        AppUpdateDialog(
            update = AvailableAppUpdate(release.tag,
                "Ryotunes ${release.tag}. APK откроется в браузере. После скачивания Android попросит подтвердить установку."),
            onDismiss = service::dismiss,
            onIgnore = service::dismiss,
            onUpdate = {
                runCatching { uri.openUri(release.url) }
                    .onSuccess { service.dismiss() }
                    .onFailure { service.feedback.value = "Не удалось открыть ссылку на APK." }
            },
        )
    }
}
