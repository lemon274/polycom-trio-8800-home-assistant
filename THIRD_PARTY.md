# Third-party work

None of the software below is stored in the repository. `app/setup.sh` downloads it at fixed versions.

| What | From | Terms |
|---|---|---|
| Okay Nabu wake word model | [esphome/micro-wake-word-models](https://github.com/esphome/micro-wake-word-models) | Apache 2.0 |
| Hey Nabu wake word model (optional) | [TaterTotterson/microWakeWords](https://github.com/TaterTotterson/microWakeWords) | **None stated.** Do not pass on an app built with it |
| TensorFlow Lite Micro | [espressif/esp-tflite-micro](https://github.com/espressif/esp-tflite-micro) | Apache 2.0 |
| TensorFlow audio front end | [tensorflow/tensorflow](https://github.com/tensorflow/tensorflow) | Apache 2.0 |
| KISS FFT | [mborgerding/kissfft](https://github.com/mborgerding/kissfft) | BSD 3-Clause |
| FlatBuffers | bundled with TensorFlow Lite Micro | Apache 2.0 |
| Opus | [opus-codec.org](https://opus-codec.org/) | BSD 3-Clause |
| Android SDK and NDK | [developer.android.com](https://developer.android.com/studio/terms) | Android SDK licence. Running the setup script means accepting it |

`app/models/check.bin` was made for this project. It is a small network trained only on computer-generated speech from [Piper](https://github.com/OHF-Voice/piper1-gpl) voices and on background features from the [CHiME-6](https://openslr.org/150/) dinner-party recordings. No recording of a real person using this phone was used. Some of those voices and recordings have their own terms, including non-commercial ones, so check them before any commercial use.

The app includes the licence texts of the parts it contains. Poly, Trio, YouTube and Home Assistant are trademarks of their owners. This project is not connected to them.
