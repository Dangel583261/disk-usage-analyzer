# Repository Guidelines

## Project Structure & Module Organization

Disk Usage Analyzer is a Java 21 desktop app built with Swing, FlatLaf, and JFreeChart. Production code lives under `src/main/java/com/tange/diskusage/`. `Main.java` launches the UI, `core/` handles scanning and the result tree, `ui/` handles Swing views and interactions, and `util/` handles formatting and file-manager integration. Tests mirror the production packages under `src/test/java/`. The GitHub Actions release workflow lives in `.github/workflows/release.yml` and publishes a portable Windows ZIP, macOS installers, and a portable JAR when a version tag is pushed.

## Build, Test, and Development Commands

Use JDK 21 or newer and Maven 3.9 or newer.

- `mvn test` runs the JUnit suite through Maven Surefire.
- `mvn clean package` runs the tests and builds the runnable JAR at `target/DiskUsageAnalyzer.jar`.
- `java -jar target/DiskUsageAnalyzer.jar` launches the desktop app. In IntelliJ IDEA, run `com.tange.diskusage.Main`.

## Coding Style & Naming Conventions

Use four spaces for Java indentation, UpperCamelCase for types, lowerCamelCase for members, and UPPER_SNAKE_CASE for constants. Follow the surrounding code and check changed files with IntelliJ inspections. Keep filesystem work off Swing's event dispatch thread and update Swing components on that thread. Preserve cross-platform traversal and skip symbolic links and Windows junctions encountered during a scan.

## Testing Guidelines

Use JUnit Jupiter and name test classes `*Test`, such as `DiskScannerTest`. Give tests descriptive method names and use `@TempDir` for filesystem fixtures so tests run without relying on local drives or paths. Add regression tests for changes to scan totals, subtree refresh, or cancellation. The build has no configured coverage threshold.

## Commit & Pull Request Guidelines

Use short, imperative commit subjects, following examples such as `Speed up scans and refresh selected folders`. In pull requests, summarize the behavior change and verification, link related issues when available, and include screenshots for visible UI changes. For platform-specific fixes, identify the operating systems tested.
