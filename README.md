# BootVIP Vision

Android screen-capture + TensorFlow Lite inference demo for the supplied YOLOv8 model.

- Android min SDK 26
- TFLite input expected: FLOAT32 NCHW `[1,3,320,320]`
- TFLite output expected: `[1,6,2100]` with two class scores
- Screen capture requires explicit Android MediaProjection consent each session.
- Detection only: no tap injection, no control of other apps, and no automated aiming.
- Detection count is written to Android logcat with tag `BootVIP`.
- The model metadata lists two classes: `Enemy_head` and `Player head`.

## Build
Push to `main`; GitHub Actions builds `app-debug.apk` and publishes it as artifact `BootVIP-debug-apk`.
