package com.tange.diskusage.core;

/**
 * Immutable snapshot of scan counters.
 *
 * @param bytes         total size of all regular files counted
 * @param files         number of regular files counted
 * @param directories   number of directories counted (excluding the scan root)
 * @param errors        number of entries that could not be read (e.g. access denied)
 * @param skippedLinks  number of symbolic links / junctions skipped
 * @param skippedSpecial number of non-regular, non-directory entries skipped
 */
public record ScanStats(
        long bytes,
        long files,
        long directories,
        long errors,
        long skippedLinks,
        long skippedSpecial) {

    public static ScanStats empty() {
        return new ScanStats(0, 0, 0, 0, 0, 0);
    }
}
