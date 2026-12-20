package com.urbanpulse.benchmark;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/** Helpers shared by the benchmarks: nearest-rank percentiles and writing results under target/benchmarks. */
final class Percentiles {

    private Percentiles() {
    }

    /** Nearest-rank percentile of nanosecond samples, in milliseconds. */
    static double ms(long[] nanos, double percentile) {
        long[] sorted = nanos.clone();
        Arrays.sort(sorted);
        int rank = (int) Math.ceil(percentile / 100.0 * sorted.length);
        return sorted[Math.max(0, rank - 1)] / 1_000_000.0;
    }

    static double ms(List<Long> nanos, double percentile) {
        return ms(nanos.stream().mapToLong(Long::longValue).toArray(), percentile);
    }

    static String fmt(double ms) {
        return String.format(java.util.Locale.ROOT, "%.3f ms", ms);
    }

    static String machine() {
        Runtime rt = Runtime.getRuntime();
        return System.getProperty("os.name") + " " + System.getProperty("os.version") + " (" + System.getProperty("os.arch")
                + "), " + rt.availableProcessors() + " CPUs visible to the JVM, Java " + System.getProperty("java.version")
                + " (" + System.getProperty("java.vendor") + "), max heap " + rt.maxMemory() / (1024 * 1024) + " MB";
    }

    static void write(String name, String markdown) throws Exception {
        Path dir = Path.of("target", "benchmarks");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(name), markdown);
        System.out.println("\n===== " + name + " =====\n" + markdown);
    }
}
