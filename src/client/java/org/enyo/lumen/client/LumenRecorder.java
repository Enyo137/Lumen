package org.enyo.lumen.client;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import jdk.jfr.Configuration;
import jdk.jfr.Recording;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * {@code /lumen record [seconds]}: a Java Flight Recorder capture of the running game (every mod,
 * packets, ticks, rendering, GC), saved to {@code <game dir>/lumen-profiles/}. For finding what
 * costs frame time on a real server, which the crowd bench can't reproduce.
 */
public final class LumenRecorder {
    private static Recording recording;

    public static synchronized String start(int seconds) throws Exception {
        if (recording != null) return "Lumen: a recording is already running.";
        Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("lumen-profiles");
        Files.createDirectories(dir);
        Path file = dir.resolve("lumen-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) + ".jfr");
        Recording r = new Recording(Configuration.getConfiguration("profile"));
        r.setName("lumen");
        r.setToDisk(true);
        r.setDestination(file);
        r.setDuration(java.time.Duration.ofSeconds(seconds));
        r.start();
        recording = r;
        org.enyo.lumen.client.crowd.CrowdDiagnostics.on = true;
        LumenClient.LOGGER.info("[lumen_profile] Recording {} s to {}", seconds, file);
        Thread watcher = new Thread(() -> {
            try {
                while (r.getState() != jdk.jfr.RecordingState.STOPPED && r.getState() != jdk.jfr.RecordingState.CLOSED) Thread.sleep(250);
            } catch (InterruptedException ignored) { }
            synchronized (LumenRecorder.class) { recording = null; }
            org.enyo.lumen.client.crowd.CrowdDiagnostics.on = false;
            r.close();
            String message = "Lumen: recording saved to " + file;
            LumenClient.LOGGER.info("[lumen_profile] {}", message);
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> { if (mc.player != null) mc.player.sendSystemMessage(Component.literal(message)); });
        }, "Lumen recorder");
        watcher.setDaemon(true);
        watcher.start();
        return "Lumen: recording for " + seconds + " s. Keep looking at the crowd; you'll get a message when it's saved.";
    }

    private LumenRecorder() { }
}
