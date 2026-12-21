#!/usr/bin/env bash
set -euo pipefail

if [[ "$(uname -s)" != Darwin ]]; then
    echo "Run this script on macOS." >&2
    exit 1
fi

for command in mvn jpackage; do
    if ! command -v "$command" >/dev/null; then
        echo "$command is required. Install JDK 21 or newer and Maven 3.9 or newer." >&2
        exit 1
    fi
done

cd "$(dirname "${BASH_SOURCE[0]}")"
mvn -B -ntp clean package

package_dir=target/portable
input_dir="$package_dir/input"
mkdir -p "$input_dir"
cp target/DiskUsageAnalyzer.jar "$input_dir/"

jpackage --type dmg \
    --name "Disk Usage Analyzer" \
    --vendor Tange \
    --input "$input_dir" \
    --main-jar DiskUsageAnalyzer.jar \
    --main-class com.tange.diskusage.Main \
    --mac-package-identifier com.tange.diskusage \
    --dest "$package_dir"

printf 'Disk image: %s\n' "$package_dir"/*.dmg
