# StickKino Stimme

Eigene Sprachausgabe-App (Android-TTS-Engine) mit der natürlichen deutschen Piper-Stimme „Thorsten“.
Läuft offline ab Android 9 (Fire OS 7), z. B. auf dem Fire TV Stick 4K Max.

StickKino spricht sie nur über die normale Android-Sprachausgabe an (wie Ivona) – StickKino selbst
bleibt dadurch ein eigenständiges, geschlossenes Programm; diese App ist wegen eSpeak NG GPL-v3.

Bauen: `./gradlew assembleRelease`, dann auf dem Fire TV
`adb install -r app/build/outputs/apk/release/app-release.apk` und
`adb shell cmd package compile -m speed -f de.stickkino.voice`.
