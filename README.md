# Disk Usage Analyzer

A fast, cross-platform desktop disk usage analyzer for Windows, macOS, and Linux, built with **Java 21**, **Swing**, **FlatLaf**, and **JFreeChart**.

Pick a drive or browse for a folder, scan it, then explore where the space went through a directory tree and an interactive pie chart.

## Features

- **Fast multithreaded scanner** — scans directory trees with a work-stealing queue and a pool of worker threads.
- **Folder tree by size** — shows subdirectories ordered by total size (files are summarized in the chart instead of cluttering the tree).
- **Interactive pie chart**
  - Shows the direct contents of the currently selected folder.
  - Click a slice to select and reveal that folder in the tree, or select a folder in the tree to drill into it.
  - Small entries are folded into an **Other** slice so labels stay readable.
  - Hover a slice for its size and percentage.
  - Theme-aware colors with no separate legend; labels are drawn directly.
- **Full selection path** — shown in the toolbar and window title.
- **Progress feedback** — a determinate progress bar and status text update once per second during a scan, with **Cancel** support.
- **Themes** — switch between dark and light themes from **View**.
- **Folder integration** — double-click a folder in the tree (or right-click → **Open in Explorer**) to open it in the system file manager.
- **Safe traversal** — symbolic links and Windows junctions/mount points are skipped rather than followed, avoiding cycles and duplicate counts.

## Requirements

- **JDK 21** or newer
- **Maven 3.9+** (to build from source)

## Build

```bash
mvn clean package
```

This produces a self-contained runnable jar (FlatLaf and JFreeChart are shaded in):

```text
target/DiskUsageAnalyzer.jar
```

## Run

```bash
java -jar target/DiskUsageAnalyzer.jar
```

You can also run the app from an IDE using `com.tange.diskusage.Main`.

## Build native packages locally

Use JDK 21 or newer with `jpackage` and Maven 3.9 or newer on your PATH. Run the script for your operating system from the repository root.

**Windows PowerShell**

```powershell
.\build-windows.ps1
```

Double-click `target/portable/Disk Usage Analyzer/Disk Usage Analyzer.exe` to launch it. To share the portable app, use `target/portable/DiskUsageAnalyzer-windows.zip`.

**macOS Terminal**

```bash
bash build-macos.sh
```

Open `target/portable/Disk Usage Analyzer.app` or share `target/portable/DiskUsageAnalyzer-macos.zip`. The app uses the architecture of the JDK that runs `jpackage`.

## Releases (GitHub Actions)

The **Release** workflow (`.github/workflows/release.yml`) builds and publishes a new GitHub Release **only when a version tag is pushed** — ordinary commits do not trigger it.

Create a release with:

```bash
git tag v1.0.0
git push origin v1.0.0
```

The workflow builds and attaches:

- `DiskUsageAnalyzer-<version>-windows-x64.zip` — portable Windows app with a bundled Java runtime
- `DiskUsageAnalyzer-<version>-macos-arm64.zip` — portable macOS app for Apple Silicon
- `DiskUsageAnalyzer-<version>-macos-x64.zip` — portable macOS app for Intel Macs
- `DiskUsageAnalyzer-<version>.jar` — portable shaded jar for any platform with Java 21+

On Windows, extract the ZIP and double-click **Disk Usage Analyzer.exe**. The launcher displays a custom pie-chart icon in Explorer. Keep the executable in the extracted folder alongside its `app` and `runtime` directories.

On macOS, extract the ZIP for your Mac and double-click **Disk Usage Analyzer.app**. The Windows and macOS apps include a Java runtime. You can run the workflow manually from **Actions → Release → Run workflow** to test the build and download the workflow artifacts.

> **Note:** Release packages are currently unsigned. Windows SmartScreen or macOS Gatekeeper may warn on launch.

## Usage

1. Choose a drive from the **Root** dropdown, or click **Browse…** to pick any folder.
2. Click **Analyze** to start scanning. Progress and counts update once per second; **Cancel** stops the scan and shows the partial result.
3. When the scan finishes:
   - The **Folders by size** tree on the left lists subdirectories ordered by size.
   - The pie chart on the right shows the contents of the selected folder.
4. Click a folder in the tree to make the pie chart show its contents.
5. Click a pie slice to select that folder in the tree and drill into it. Deep selections automatically expand the tree.
6. Double-click a folder to open it in your system file manager.
7. Click **Refresh** or press **F5** to rescan the selected folder and its subfolders. With no folder selected, Refresh rescans the displayed root.

## What the scan counts

The status bar reports total bytes, files, folders, errors, and elapsed time.

- **Folders** — number of directories discovered (excluding the scan root).
- **Errors** — entries that could not be read: typically `AccessDeniedException` on protected system folders, vanished files, or invalid device names. File contents are never opened; only metadata and directory listings are read.
- **Skipped links** — symbolic links and Windows junctions/mount points that are intentionally not followed.

## Project Structure

```text
.github/workflows/release.yml    # Tag-triggered release builds (zip/jar)
src/main/java/com/tange/diskusage/
├── Main.java                     # App entry point, sets FlatLaf dark theme
├── core/
│   ├── DiskScanner.java          # Multithreaded directory traversal + size roll-up
│   ├── FileNode.java             # Compact directory/file tree node
│   ├── ScanRequest.java          # Root path + worker thread configuration
│   ├── ScanResult.java           # Completed scan outcome
│   ├── ScanProgress.java         # Progress snapshot and completion estimate
│   ├── ScanStats.java            # Aggregate counters
│   └── ScanListener.java         # Scan callbacks
├── ui/
│   ├── MainFrame.java            # Main window, toolbar, progress, status bar
│   ├── FileTreePanel.java        # Subdirectory tree with selection/reveal
│   └── PieChartPanel.java        # Themed JFreeChart pie chart
└── util/
    ├── Explorer.java             # Open folders in the system file manager
    └── FormatUtils.java          # Human-readable sizes, counts, percentages, durations
```

## Platform Notes

- The application is pure Java and the shaded jar is cross-platform.
- On Windows, the **Root** dropdown lists drive letters (`C:\`, `D:\`, …).
- On macOS/Linux, `File.listRoots()` exposes `/`; use **Browse…** to reach mounted volumes such as `/Volumes`.
- On macOS, protected folders (for example under `~/Library` or `/System`) may require Full Disk Access, otherwise they are counted as errors.
- Scanning `/` on macOS can traverse APFS firmlinks under `/System/Volumes/Data`, so some data may be represented twice in totals.
