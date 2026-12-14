# Ryotunes для Android

Музыкальный плеер с «Моей волной», локальной медиатекой и выбором каталога. Здесь лежат исходники тестовых сборок и APK для Android ARM64. Сборки предварительные.

- [Скачать APK или посмотреть изменения](../../releases)
- [Лицензия GNU AGPL v3](LICENSE)
- [Происхождение кода и встроенных плагинов](NOTICE.md)

## Сборка

Нужны JDK 21, Android SDK (платформа указана в `gradle/libs.versions.toml`), NDK и Rust. Установите SDK и задайте `ANDROID_HOME`. Пример для тестовой сборки:

```sh
./gradlew :composeApp:assembleStableDebug -PryotunesArm64Only=true -PryotunesBeta=36 -PryotunesPublicBeta=true -PryotunesReleaseChannel=krukovaleksandr2007-web/ryotunes-releases
```

Параметр `ryotunesPublicBeta` отключает режим отладки в APK, сохраняя зависимости тестового варианта. Для собственных релизов используйте свой Android-ключ. Ключ подписи и настройки аккаунтов не входят в репозиторий.

Ryotunes проверяет GitHub Releases при открытии. Если доступна новая версия, нажмите «Обновить» и подтвердите установку в Android.
