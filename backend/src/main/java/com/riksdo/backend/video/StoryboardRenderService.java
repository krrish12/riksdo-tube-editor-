package com.riksdo.backend.video;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class StoryboardRenderService {
    private static final long FREE_API_INTERVAL_MS = 45_000L;
    private final HttpClient http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(30)).followRedirects(HttpClient.Redirect.NORMAL).build();
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final Object providerRateLock = new Object();
    private long lastProviderRequestAt;
    private final Map<String, Job> jobs = new ConcurrentHashMap<>();

    public record JobView(String jobId, String status, int completedScenes, int totalScenes,
                          String message, String error) {}
    private static final class Job {
        volatile String status = "QUEUED";
        volatile int completed;
        volatile int total;
        volatile String message = "Waiting to start";
        volatile String error;
        volatile Path output;
        volatile long updatedAt = System.currentTimeMillis();
        void update(String text) { message = text; updatedAt = System.currentTimeMillis(); }
    }

    public JobView submit(Map<String, Object> storyboard, String aspectRatio) {
        Object raw = storyboard.get("scenes");
        if (!(raw instanceof List<?> scenes) || scenes.size() < 2 || scenes.size() > 20) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Storyboard must contain 2 to 20 scenes.");
        }
        if (!"9:16".equals(aspectRatio) && !"16:9".equals(aspectRatio)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Aspect ratio must be 9:16 or 16:9.");
        }
        String id = UUID.randomUUID().toString();
        Job job = new Job();
        job.total = scenes.size();
        jobs.put(id, job);
        executor.submit(() -> render(id, job, scenes, aspectRatio));
        return view(id, job);
    }

    public JobView status(String id) {
        Job job = jobs.get(id);
        if (job == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Render job not found.");
        return view(id, job);
    }

    public Path output(String id) {
        Job job = jobs.get(id);
        if (job == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Render job not found.");
        if (!"SUCCEEDED".equals(job.status) || job.output == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Video is not ready yet.");
        }
        return job.output;
    }

    private JobView view(String id, Job job) {
        return new JobView(id, job.status, job.completed, job.total, job.message, job.error);
    }

    private void render(String id, Job job, List<?> scenes, String aspectRatio) {
        Path root = null;
        try {
            job.status = "RUNNING";
            root = Files.createTempDirectory("riksdo-ai-render-");
            List<Path> clips = new ArrayList<>();
            int index = 0;
            for (Object item : scenes) {
                index++;
                if (!(item instanceof Map<?, ?> scene)) throw new IOException("Scene " + index + " is invalid.");
                Object rawPrompt = scene.get("visualPrompt");
                String prompt = rawPrompt == null ? "" : String.valueOf(rawPrompt).trim();
                if (prompt.isBlank()) throw new IOException("Scene " + index + " has no visual prompt.");
                String fullPrompt = "Cinematic storyboard frame, coherent visual storytelling, high quality composition, no captions or watermarks. " + prompt;
                job.update("Generating AI image " + index + " of " + scenes.size() + "…");
                byte[] image = generateImageRateLimited(fullPrompt, aspectRatio, job, index);
                Path imageFile = root.resolve(String.format("scene-%02d.jpg", index));
                Files.write(imageFile, image);
                int seconds = 8;
                Object duration = scene.get("durationSeconds");
                if (duration instanceof Number number) seconds = Math.max(5, Math.min(15, number.intValue()));
                Path clip = root.resolve(String.format("clip-%02d.mp4", index));
                makeClip(imageFile, clip, seconds, aspectRatio);
                clips.add(clip);
                job.completed = index;
            }
            job.update("Assembling all scene images into the MP4…");
            Path list = root.resolve("concat.txt");
            StringBuilder entries = new StringBuilder();
            for (Path clip : clips) entries.append("file '").append(clip.toAbsolutePath()).append("'\n");
            Files.writeString(list, entries, StandardCharsets.UTF_8);
            Path output = root.resolve("riksdo-video.mp4");
            run(List.of("ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-f", "concat",
                "-safe", "0", "-i", list.toAbsolutePath().toString(), "-c:v", "libx264",
                "-preset", "veryfast", "-crf", "23", "-pix_fmt", "yuv420p",
                "-movflags", "+faststart", output.toAbsolutePath().toString()), Duration.ofMinutes(5));
            job.output = output;
            job.status = "SUCCEEDED";
            job.update("Video ready. Download it now.");
        } catch (Exception ex) {
            job.status = "FAILED";
            job.error = ex.getMessage() == null ? "Image generation failed." : ex.getMessage();
            job.update("Render failed.");
            if (root != null) deleteTree(root);
        }
    }

    private byte[] generateImageRateLimited(String prompt, String ratio, Job job, int sceneNumber) throws Exception {
        // Requests stay sequential. Do not guess a provider-wide delay; retry only when
        // the provider explicitly signals throttling or a temporary server failure.
        int maxAttempts = 4;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                job.update("Generating AI image " + sceneNumber + " of " + job.total
                    + (attempt > 1 ? " (retry " + attempt + ")" : "") + "…");
                return generateImage(prompt, ratio);
            } catch (ProviderHttpException ex) {
                if (attempt == maxAttempts || (ex.statusCode != 429 && ex.statusCode < 500)) {
                    throw ex;
                }
                long delayMs = ex.retryAfterSeconds > 0
                    ? Math.min(ex.retryAfterSeconds * 1000L, 120_000L)
                    : Math.min(5_000L * (1L << (attempt - 1)), 60_000L);
                job.update("Image service is busy. Retrying scene " + sceneNumber
                    + " in " + (delayMs / 1000) + " seconds…");
                Thread.sleep(delayMs);
            }
        }
        throw new IOException("Image generation failed after retries.");
    }

    private static final class ProviderHttpException extends IOException {
        final int statusCode;
        final long retryAfterSeconds;
        ProviderHttpException(int statusCode, long retryAfterSeconds) {
            super("Free image provider returned HTTP " + statusCode
                + ". The service may be busy; please retry later.");
            this.statusCode = statusCode;
            this.retryAfterSeconds = retryAfterSeconds;
        }
    }

    private byte[] generateImage(String prompt, String ratio) throws Exception {
        String encoded = URLEncoder.encode(prompt, StandardCharsets.UTF_8).replace("+", "%20");
        int width = "9:16".equals(ratio) ? 432 : 768;
        int height = "9:16".equals(ratio) ? 768 : 432;
        URI uri = URI.create("https://image.pollinations.ai/prompt/" + encoded
            + "?width=" + width + "&height=" + height + "&nologo=true");
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(120))
            .header("Accept", "image/jpeg,image/png").GET().build();
        HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        String type = response.headers().firstValue("content-type").orElse("");
        if (response.statusCode() != 200) {
            long retryAfter = response.headers().firstValue("retry-after")
                .map(value -> {
                    try { return Long.parseLong(value.trim()); }
                    catch (NumberFormatException ignored) { return 0L; }
                }).orElse(0L);
            throw new ProviderHttpException(response.statusCode(), retryAfter);
        }
        if (!type.startsWith("image/") || response.body().length < 1000) {
            throw new IOException("Free image provider returned an invalid image response.");
        }
        return response.body();
    }

    private void makeClip(Path image, Path output, int seconds, String ratio) throws Exception {
        String size = "9:16".equals(ratio) ? "720:1280" : "1280:720";
        String filter = "scale=" + size + ":force_original_aspect_ratio=increase,crop=" + size
            + ",setsar=1,format=yuv420p";
        run(List.of("ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-loop", "1",
            "-framerate", "24", "-i", image.toAbsolutePath().toString(), "-t", String.valueOf(seconds),
            "-vf", filter, "-r", "24", "-c:v", "libx264", "-preset", "veryfast",
            "-pix_fmt", "yuv420p", output.toAbsolutePath().toString()), Duration.ofMinutes(2));
    }

    private void run(List<String> command, Duration timeout) throws Exception {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        boolean done = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
        if (!done) { process.destroyForcibly(); throw new IOException("FFmpeg timed out."); }
        if (process.exitValue() != 0) {
            String detail = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            throw new IOException("FFmpeg failed: " + detail);
        }
    }

    private void deleteTree(Path root) {
        try (var paths = Files.walk(root)) {
            paths.sorted((a,b) -> b.compareTo(a)).forEach(p -> { try { Files.deleteIfExists(p); } catch (IOException ignored) {} });
        } catch (IOException ignored) {}
    }
}
