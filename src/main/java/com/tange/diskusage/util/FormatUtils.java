package com.tange.diskusage.util;

import java.util.Locale;

/** Human-readable formatting of sizes, counts and percentages. */
public final class FormatUtils {

    private static final String[] UNITS = {"B", "KB", "MB", "GB", "TB", "PB"};

    private FormatUtils() {
    }

    public static String bytes(long value) {
        double abs = Math.abs((double) value);
        int unit = 0;
        while (abs >= 1024 && unit < UNITS.length - 1) {
            abs /= 1024;
            unit++;
        }
        String number = unit == 0 ? Long.toString(Math.abs(value)) : String.format(Locale.US, "%.1f", abs);
        String sign = value < 0 ? "-" : "";
        return sign + number + " " + UNITS[unit];
    }

    public static String count(long value) {
        return String.format(Locale.US, "%,d", value);
    }

    public static String percent(double fraction) {
        return String.format(Locale.US, "%.1f%%", fraction * 100);
    }

    /** Formats a duration as mm:ss or h:mm:ss. */
    public static String duration(long millis) {
        long totalSeconds = Math.max(0, millis / 1000);
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        if (hours > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.US, "%02d:%02d", minutes, seconds);
    }
}
