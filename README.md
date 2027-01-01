# Transy

An Android recorder that writes down speech on the phone. English and Korean are tested; other languages can be downloaded.
Speech recognition uses [TinyASR](https://github.com/dkaraush/tinyasr). Search, import and AI notes are planned.

**[Website](https://lester0961.github.io/transy/)**, with a live demo in the browser.

**[Download the preview](https://github.com/Lester0961/transy/releases)** for Android 10 or later on 64-bit ARM phones.
It is tested on an emulator, not yet on a physical phone.

## Building

Builds, tests and emulator runs happen in GitHub Actions (see `.github/workflows`).
The debug APK is attached to each run of the `android` workflow.
A `v*` tag builds, signs, tests and publishes a release.
