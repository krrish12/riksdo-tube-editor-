package com.riksdo.backend.video;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class VideoMergeService {
    private static final int MAX_CLIPS = 20;
    private static final long MAX_CLIP_BYTES = 50L * 1024 * 1024;
    private static final long MAX_TOTAL_BYTES = 250L * 1024 * 1024;

    public byte[] merge(List<MultipartFile> clips) {
        if (clips == null || clips.size() < 2 || clips.size() > MAX_CLIPS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Provide between 2 and 20 scene clips to assemble a project.");
        }

        Path workDir = null;
        try {
            workDir = Files.createTempDirectory("riksdo-merge-");
            StringBuilder concat = new StringBuilder();
            long totalBytes = 0;
            int index = 0;
            for (MultipartFile clip : clips) {
                if (clip == null || clip.isEmpty()) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A scene clip is empty.");
                }
                long size = clip.getSize();
                if (size > MAX_CLIP_BYTES) {
                    throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
                        "Each scene clip must be 50 MB or smaller.");
                }
                totalBytes += size;
                if (totalBytes > MAX_TOTAL_BYTES) {
                    throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
                        "The combined scene clips must be 250 MB or smaller.");
                }
                String contentType = clip.getContentType();
                if (contentType != null && !contentType.equals("video/mp4") &&
                    !contentType.equals("application/octet-stream")) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Scene clips must be MP4 files.");
                }
                Path file = workDir.resolve(String.format("scene-%02d.mp4", ++index));
                clip.transferTo(file);
                concat.append("file '").append(file.getFileName()).append("'\n");
            }

            Path listFile = workDir.resolve("clips.txt");
            Path outputFile = workDir.resolve("riksdo-final.mp4");
            Path logFile = workDir.resolve("ffmpeg.log");
            Files.writeString(listFile, concat, StandardCharsets.UTF_8);

            Process process = new ProcessBuilder(
                "ffmpeg", "-hide_banner", "-loglevel", "error", "-y",
                "-f", "concat", "-safe", "0", "-i", listFile.getFileName().toString(),
                "-c:v", "libx264", "-preset", "veryfast", "-crf", "23",
                "-c:a", "aac", "-b:a", "128k", "-movflags", "+faststart",
                outputFile.getFileName().toString()
            ).directory(workDir.toFile()).redirectErrorStream(true)
                .redirectOutput(logFile.toFile()).start();

            boolean finished = process.waitFor(Duration.ofMinutes(8).toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT,
                    "Video assembly took too long. Try fewer or shorter clips.");
            }
            if (process.exitValue() != 0 || !Files.exists(outputFile) || Files.size(outputFile) == 0) {
                String detail = Files.exists(logFile)
                    ? Files.readString(logFile, StandardCharsets.UTF_8) : "No FFmpeg details available.";
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "FFmpeg could not assemble the scene clips. " + detail);
            }
            return Files.readAllBytes(outputFile);
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Video assembly was interrupted.");
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Video assembly is unavailable. Confirm FFmpeg is installed on the backend.");
        } finally {
            if (workDir != null) {
                try (var paths = Files.walk(workDir)) {
                    paths.sorted((a, b) -> b.compareTo(a)).forEach(path -> {
                        try { Files.deleteIfExists(path); } catch (IOException ignored) {}
                    });
                } catch (IOException ignored) {}
            }
        }
    }
}
