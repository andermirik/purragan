# Purragan

Purragan запускает беспроводной CarPlay на штатном Android 9 головного устройства Changan UNI-V (ARM64). Один установочный файл содержит оболочку и приёмник. [Скачать Purragan.apk](https://github.com/andermirik/purragan/releases/latest/download/Purragan.apk).

## Как обновить приложение в машине

На стоянке включите режим модема на iPhone. Начиная с Purragan 1.15.3 откройте «Wi-Fi iPhone» и нажмите «Подключиться к iPhone». При первом подключении выберите сеть и введите пароль. В 1.15.2 выбор Wi-Fi находится в разделе «Обновления». На время подключения CarPlay прервётся. Откройте «Обновления», нажмите «Обновить список», выберите более новую версию и подтвердите установку в Android. Если система запросит разрешение на установку из этого источника, предоставьте его Purragan. Затем вернитесь к CarPlay.

После установки 1.15.5 следующие обновления загружаются в четыре потока. Если от сервера нет данных 12 секунд, приложение повторяет запрос до четырёх раз. После длительного обрыва или закрытия приложения снова выберите «Установить» для той же версии. Начало загрузки другой версии удаляет старые части. Для сборки APK требуется свободное место примерно на два файла. Если GitHub не передаёт SHA-256 или не поддерживает загрузку по частям, Purragan скачивает файл целиком без докачки.

Для обновления через GitHub не нужны Mac, ADB или токен на ГУ. Некоторые функции самого приложения зависят от прав и служб конкретной прошивки. Установка APK сама по себе их не предоставляет.

## Сборка из исходников

Понадобятся Git, Bash, Python 3 с venv, OpenSSL, zip, JDK 21 или новее, Android SDK (платформы 28 и 36, Build Tools с D8 и apksigner, NDK), Rust stable, CMake, pkg-config и доступ к сети для Cargo и Skia. На Mac укажите абсолютные пути в переменных окружения. В примере замените версии каталогов на установленные.

```bash
git clone https://github.com/andermirik/purragan.git
cd purragan
export JAVA_HOME="$(/usr/libexec/java_home)"
export ANDROID_HOME="$HOME/Library/Android/sdk"
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/30.0.16248370"
export BUILD_TOOLS="$ANDROID_HOME/build-tools/36.0.0"
rustup target add aarch64-linux-android
cargo install cargo-ndk --version 4.1.2 --locked
python3 -m venv toolchain/frida-host
toolchain/frida-host/bin/python -m pip install frida==17.32.3 frida-tools==14.13.2
curl -fL https://github.com/frida/frida/releases/download/17.32.3/frida-inject-17.32.3-android-arm64.xz \
  -o toolchain/frida-inject-17.32.3-android-arm64.xz
bash build.sh
```

Результат сборки находится в `nyanplay/Purragan.apk`. Для нестандартной установки SDK можно явно задать `ANDROID_28` (путь к android.jar), `ANDROID_D8_JAR` и `FRIDA_PYTHON`. GStreamer для ARM64 уже включён в дерево. При первом запуске создаются локальная пара для Android Auto и тестовая подпись в `~/.local/share/purragan/dev`. Тестовая сборка не обновит установленный релиз. Не удаляйте рабочую версию ради проверки подписи.

## Как выпустить обновление

1. Увеличьте versionCode и versionName в `nyanplay/AndroidManifest.xml`. После 1.15.5 нужен код выше 62. Если менялся встроенный приёмник, синхронно увеличьте его versionCode в `package_apk.py` и VERSION в `nyanplay/ReceiverInstaller.java`, обновите имя версии и ссылки на промежуточный APK в обоих скриптах упаковки.
2. Перед запуском `bash build.sh` задайте SIGN_STORE и SIGN_PASS_FILE. Это абсолютные пути к прежнему хранилищу подписи и файлу пароля вне репозитория. Оба APK подписываются одним ключом. Сверьте SHA-256 сертификата с 1.15.1, он должен быть `9b5e6f1eb2839429122d6468c60c439caa1ec8fd32d9f876690936d43266d495`.
3. Отправьте изменения в GitHub. [Создайте релиз](https://github.com/andermirik/purragan/releases/new) с новым тегом на соответствующем коммите. Прикрепите только итоговый файл **Purragan.apk** и опубликуйте стабильный релиз. GitHub Actions не требуются.
4. На ГУ откройте «Обновления». Список включает стабильные публикации с APK среди последних 30 релизов. При скачивании приложение сверяет доступную контрольную сумму, пакет, подпись и код версии. Одного изменения тега недостаточно.

Первый тег v1.15.1 появился до импорта исходников. Для разработки используйте main. [Карта кода и контекст](CONTEXT.md).

Based on LIVI by Lasse Heitgres (https://github.com/f-io/LIVI)

См. [лицензию LIVI](LIVI-main/LICENSE) и [дополнительные условия](LIVI-main/NOTICE).
