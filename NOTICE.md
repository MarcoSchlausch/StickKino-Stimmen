# StickKino Stimme – enthaltene Fremdsoftware

StickKino Stimme ist freie Software unter der GNU General Public License v3 (siehe `LICENSE`).

| Bestandteil | Version | Lizenz | Quelle |
|---|---|---|---|
| sherpa-onnx (JNI-Bibliothek, Kotlin-API `Tts.kt`) | 1.13.8 | Apache-2.0 | https://github.com/k2-fsa/sherpa-onnx |
| ONNX Runtime | aus sherpa-onnx 1.13.8 | MIT | https://github.com/microsoft/onnxruntime |
| eSpeak NG (in sherpa-onnx eingebaut, Daten in `assets/espeak-ng-data`) | aus sherpa-onnx 1.13.8 | GPL-3.0 | https://github.com/espeak-ng/espeak-ng |
| piper-phonemize (in sherpa-onnx eingebaut) | – | MIT | https://github.com/rhasspy/piper-phonemize |
| Stimme „Thorsten“ (Piper, medium) | – | CC0 | https://github.com/thorstenMueller/Thorsten-Voice |

Die Bibliotheken stammen unverändert aus `sherpa-onnx-v1.13.8-android.tar.bz2`, die Stimme aus
`vits-piper-de_DE-thorsten-medium.tar.bz2` (Release „tts-models“ von k2-fsa/sherpa-onnx).
Ab sherpa-onnx 2.0 ist eSpeak NG nicht mehr enthalten; deshalb wird hier 1.13.8 verwendet.
