# Bundled plugins in Ryotunes Android
- [YouTube Music 0.2.1](https://github.com/piper-plumber/spotube-plugin-youtube-music/tree/0.2.1), Piper Plumber, AGPL-3.0-or-later. Default search catalog. Its existing Google sign-in remains in charge of authentication.
- [Spotify 1.1.0](https://github.com/sonic-liberation/spotube-plugin-spotify/tree/1.1.0), Sonic Liberation, AGPL-3.0-or-later. Optional search catalog, not the source of audio playback.
- The two archives are the corresponding upstream release artifacts. Their SHA-256 digests and exact declared cookie domains are pinned in `RyotunesBundledPlugins.kt`. No signed-in sessions are included. Spotube's NewPipe YouTube and LRCLib are retained, and other plugins use the existing installer.

Не включён в APK: [патч кеша сохранённых альбомов и плейлистов YouTube Music](patches/youtube-music-0.2.1-cache.patch) для исходников тега 0.2.1. Перед включением нужно пересобрать пакет и проверить обновление уже установленного плагина.
