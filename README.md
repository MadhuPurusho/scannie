![scannie — Your handwriting, page for page.](docs/scannie.svg)

<p align="center">
  <strong><a href="https://github.com/MadhuPurusho/scannie/releases/download/v1.4/scannie-1.4.apk">Download the Android APK</a></strong>
  &nbsp; · &nbsp; <a href="https://github.com/MadhuPurusho/scannie/releases/tag/v1.4">Release notes</a>
  &nbsp; · &nbsp; <a href="#build-from-source">Build from source</a>
  &nbsp; · &nbsp; <a href="LICENSE">MIT license</a>
</p>

**scannie** is a free, open-source Android app for scanning handwritten notes. Photograph a page, check the crop, and keep going until your whole notebook is in one PDF. Handwriting, sketches and diagrams stay together as images.

Scanning and PDF creation work offline. The app has no internet permission, accounts, ads or analytics.

## Get started

Download [scannie 1.4](https://github.com/MadhuPurusho/scannie/releases/download/v1.4/scannie-1.4.apk) on a phone running **Android 9 or newer**. Open the APK to install it. Choose **Scan a page** and allow camera access, or tap **Photos** to use an existing image.

![Illustrated guide showing the camera, the four crop handles at a notebook fold, and the Save and Share actions.](docs/scan.svg)

1. **Frame one page.** Put the notebook on a contrasting surface. Keep the four corners in view and tap the shutter.
2. **Check the outline.** Drag a handle if the outline crosses the fold. **Full** resets the crop to the whole photo. **Preview** lets you check the result and choose a filter.
3. **Keep scanning.** Tap **Continue** to add the page and reopen the camera. Tap **Finish** on the last page and give your PDF a name.

To review the draft between shots, tap **Done** in the camera. Tap a page to inspect or remove it, then choose **Finish PDF**.

## Choose a filter

![Illustration of a shaded sheet and the same sheet with brighter paper and more visible ink.](docs/filters.svg)

| Filter | What it does | Try it for |
| --- | --- | --- |
| **Original** | Keeps the photographed colors and lighting after cropping. | Pencil sketches and subtle shading |
| **Clean** | Estimates the light across the page and adjusts contrast locally. | Uneven light and shadows near the binding |
| **Gray** | Removes color and increases contrast. | Dark ink on pale paper |

The illustration shows how the filters work. Results depend on the photo. Perspective correction straightens angled pages, but tightly curved paper may still look bent. The PDF preserves the photographed writing as images, so the text is not searchable.

## Find and share your scans

**Save** keeps the PDF in your library. **Share** saves it first and opens the Android share sheet. If you close the share sheet, your copy stays in the library.

Tap a PDF to read it. The **•••** menu lets you rename it, share it, save a copy elsewhere or delete it. **Import PDF** brings an existing file into the library.

> [!TIP]
> The library and current draft live inside the app. Use **Save a copy** for anything you want to keep after uninstalling scannie or clearing its data.

## Build from source

The [build script](build.sh) uses Bash and the Android SDK tools directly. It compiles the Java source, packages and aligns the APK, then signs it and verifies the signature. There are no Gradle or third-party runtime dependencies.

### 1. Install the tools

On macOS or Linux, install Git, Bash, JDK 17, `zip`, OpenSSL and the Android SDK command-line tools. Set `JAVA_HOME` to your JDK and `ANDROID_HOME` to the Android SDK directory.

<details>
<summary>macOS example</summary>

```bash
export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
export ANDROID_HOME="$HOME/Library/Android/sdk"
```

</details>

<details>
<summary>Linux example</summary>

With JDK 17 selected as the default Java compiler, run

```bash
export JAVA_HOME="$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")"
export ANDROID_HOME="$HOME/Android/Sdk"
```

</details>

Adjust the paths if you installed the SDK elsewhere. In Android Studio’s SDK Manager, install **Android SDK Platform 35** and **Android SDK Build-Tools 35.0.0**. You can also install both from a terminal.

```bash
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" "platforms;android-35" "build-tools;35.0.0"
```

### 2. Build the APK

```bash
git clone --branch v1.4 https://github.com/MadhuPurusho/scannie.git
cd scannie
./build.sh
```

The output is `scannie-1.4.apk` in the project root. For a custom SDK layout, set `BUILD_TOOLS` to the directory containing `aapt2` and `ANDROID_JAR` to the full path of Platform 35’s `android.jar`.

### 3. Install your build

Transfer the APK to your phone and open it, or use Android platform-tools with a connected device that has USB debugging enabled.

```bash
adb install -r scannie-1.4.apk
```

> [!IMPORTANT]
> Your first build generates a private signing key in `.keys/`. Keep both files together and back them up privately. Android requires the same key for updates. A locally signed build cannot update the GitHub release. Export important PDFs before switching installations.

### Run the checks

With JDK 17 selected, run `bash tests/run.sh`. The checks cover page corners, notebook folds, filters, PDF creation and library storage. The last line gives the path to a sample PDF.

On macOS with Swift installed, run `swift tests/check.swift /path/to/test.pdf` using that path to render both pages with PDFKit.

## Explore the code

| Area | Source |
| --- | --- |
| Camera and capture | [Capture.java](src/Capture.java) |
| Perspective crop and bitmap processing | [PageImage.java](src/PageImage.java) |
| Edge detection and filters | [Paper.java](src/Paper.java) |
| Crop handles and screens | [Frame.java](src/Frame.java) · [Main.java](src/Main.java) |
| PDF creation and storage | [Pdf.java](src/Pdf.java) · [Library.java](src/Library.java) |
| Read-only sharing | [SharedPdf.java](src/SharedPdf.java) |

The Android package name `org.paperleaf.notes` dates back to the first builds and keeps updates compatible.

## License

scannie is available under the [MIT License](LICENSE).
