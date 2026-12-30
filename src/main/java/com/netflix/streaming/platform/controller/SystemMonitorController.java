package com.netflix.streaming.platform.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

@RestController
@RequestMapping("/api/admin/system")
@PreAuthorize("hasRole('ADMIN')")
public class SystemMonitorController {

    private static Path resolveTempVaultPath() {
        return Paths.get(System.getProperty("java.io.tmpdir"), "PulseStream");
    }

    @GetMapping("/storage")
    public ResponseEntity<Map<String, Object>> getStorageStats() {
        Map<String, Object> stats = new HashMap<>();
        Path vaultPath = resolveTempVaultPath();
        File spaceTarget = resolveExistingDirectoryForDiskStats(vaultPath);

        long totalSpace = spaceTarget.getTotalSpace();
        long freeSpace = spaceTarget.getFreeSpace();
        long pulseStreamUsage = calculateDirectorySize(vaultPath);

        double usagePercent = totalSpace > 0
                ? ((double) pulseStreamUsage / totalSpace) * 100.0
                : 0.0;

        String osName = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String driveLabel = osName.contains("win")
                ? "Host Temp Storage"
                : "VM Temp Vault (/tmp/PulseStream)";

        stats.put("driveLabel", driveLabel);
        stats.put("driveTotalGB", formatToGB(totalSpace));
        stats.put("driveFreeGB", formatToGB(freeSpace));
        stats.put("pulseStreamUsageGB", formatToGB(pulseStreamUsage));
        stats.put("usagePercentage", String.format(Locale.US, "%.1f", usagePercent));

        return ResponseEntity.ok(stats);
    }

    private File resolveExistingDirectoryForDiskStats(Path vaultPath) {
        if (Files.exists(vaultPath)) {
            return vaultPath.toFile();
        }
        Path tmpDir = Paths.get(System.getProperty("java.io.tmpdir"));
        if (Files.exists(tmpDir)) {
            return tmpDir.toFile();
        }
        return new File("/");
    }

    private long calculateDirectorySize(Path path) {
        if (!Files.exists(path)) return 0L;

        try (Stream<Path> walk = Files.walk(path)) {
            return walk.filter(Files::isRegularFile)
                    .mapToLong(p -> {
                        try {
                            return Files.size(p);
                        } catch (IOException e) {
                            return 0L;
                        }
                    })
                    .sum();
        } catch (IOException e) {
            return 0L;
        }
    }

    private double formatToGB(long bytes) {
        return Math.round((bytes / (1024.0 * 1024.0 * 1024.0)) * 100.0) / 100.0;
    }
}