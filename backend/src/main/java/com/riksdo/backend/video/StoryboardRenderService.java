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
    private final HttpClient http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(30)).followRedirects(HttpClient.Redirect.NORMAL).build();
    private final ExecutorService executor = Executors.newFixedThreadPool(4);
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
        volatile List<Path> sceneImages = new ArrayList<>();
        volatile long updatedAt = System.currentTimeMillis();
        void update(String text) { message = text; updatedAt = System.currentTimeMillis(); }
    }

    public JobView submit(Map<String, Object> storyboard, String aspectRatio) {
        return submit(storyboard, aspectRatio, "English");
    }

    public JobView submit(Map<String, Object> storyboard, String aspectRatio, String language) {
        return submit(storyboard, aspectRatio, language, null);
    }

    public JobView submit(Map<String, Object> storyboard, String aspectRatio, String language, String musicBase64) {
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
        System.out.println("RIKSDO_RENDER_QUEUED jobId=" + id + " scenes=" + scenes.size()
            + " activeWorkers=" + ((java.util.concurrent.ThreadPoolExecutor) executor).getActiveCount()
            + " queuedJobs=" + ((java.util.concurrent.ThreadPoolExecutor) executor).getQueue().size());
        executor.submit(() -> render(id, job, scenes, aspectRatio, language, musicBase64));
        return view(id, job);
    }

    public JobView status(String id) {
        Job job = jobs.get(id);
        if (job == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Render job not found.");
        return view(id, job);
    }

    public Path scenePreview(String id, int index) {
        Job job = jobs.get(id);
        if (job == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Render job not found.");
        List<Path> previews = job.sceneImages;
        if (index < 0 || index >= previews.size()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Scene preview is not ready yet.");
        Path image = previews.get(index);
        if (!Files.isRegularFile(image)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Scene preview is not available.");
        return image;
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

    private void render(String id, Job job, List<?> scenes, String aspectRatio, String language, String musicBase64) {
        Path root = null;
        try {
            job.status = "RUNNING";
            job.update("Starting scene image generation…");
            System.out.println("RIKSDO_RENDER_STARTED jobId=" + id + " totalScenes=" + scenes.size());
            root = Files.createTempDirectory("riksdo-ai-render-");
            List<Path> images = new ArrayList<>();
            List<Integer> durations = new ArrayList<>();
            int index = 0;
            for (Object item : scenes) {
                index++;
                if (!(item instanceof Map<?, ?> scene)) throw new IOException("Scene " + index + " is invalid.");
                Object rawPrompt = scene.get("visualPrompt");
                String prompt = rawPrompt == null ? "" : String.valueOf(rawPrompt).trim();
                if (prompt.isBlank()) throw new IOException("Scene " + index + " has no visual prompt.");
                String fullPrompt = "Cinematic storyboard frame, coherent visual storytelling, high quality composition, no captions or watermarks. " + prompt;
                String lowerPrompt = prompt.toLowerCase(java.util.Locale.ROOT);
                boolean femaleCharacter = java.util.List.of("woman", "women", "girl", "female", "mother",
                    "daughter", "bride", "actress", "lady", "sister", "grandmother").stream()
                    .anyMatch(lowerPrompt::contains);
                if (femaleCharacter && !lowerPrompt.contains("indian woman")
                    && !lowerPrompt.contains("indian girl") && !lowerPrompt.contains("indian female")) {
                    fullPrompt += " If a female person is visible, portray her as an Indian woman, with natural Indian features and context-appropriate, modest clothing. Keep the character consistent with the scene and avoid stereotypes.";
                }
                job.update("Generating AI image " + index + " of " + scenes.size() + "…");
                byte[] image = generateImageRateLimited(fullPrompt, aspectRatio, job, index);
                Path imageFile = root.resolve(String.format("scene-%02d.jpg", index));
                Files.write(imageFile, image);
                int seconds = 8;
                Object duration = scene.get("durationSeconds");
                if (duration instanceof Number number) seconds = Math.max(5, Math.min(15, number.intValue()));
                images.add(imageFile);
                job.sceneImages = new ArrayList<>(images);
                durations.add(seconds);
                job.completed = index;
            }
            job.update("Adding cinematic camera motion, voice-over and background music…");
            Path manifest = root.resolve("manifest.json");
            Path musicFile = null;
            if (musicBase64 != null && !musicBase64.isBlank()) {
                byte[] musicBytes = java.util.Base64.getDecoder().decode(musicBase64);
                if (musicBytes.length > 15 * 1024 * 1024) throw new IOException("Background music must be 15 MB or smaller.");
                musicFile = root.resolve("background-music");
                Files.write(musicFile, musicBytes);
            }
            StringBuilder json = new StringBuilder();
            json.append("{\"aspectRatio\":").append(jsonString(aspectRatio))
                .append(",\"language\":").append(jsonString(language));
            if (musicFile != null) json.append(",\"musicPath\":").append(jsonString(musicFile.toAbsolutePath().toString()));
            json.append(",\"scenes\":[");
            for (int i = 0; i < images.size(); i++) {
                if (i > 0) json.append(",");
                Object original = scenes.get(i);
                String narration = original instanceof Map<?, ?> map && map.get("narration") != null
                    ? String.valueOf(map.get("narration")) : "";
                json.append("{\"image\":").append(jsonString(images.get(i).toAbsolutePath().toString()))
                    .append(",\"narration\":").append(jsonString(narration))
                    .append(",\"durationSeconds\":").append(durations.get(i)).append("}");
            }
            json.append("]}");
            Files.writeString(manifest, json.toString(), StandardCharsets.UTF_8);
            Path output = root.resolve("riksdo-video.mp4");
            run(List.of("python3", "/app/opencv_render.py", manifest.toAbsolutePath().toString(),
                output.toAbsolutePath().toString()), Duration.ofMinutes(10));
            job.output = output;
            job.status = "SUCCEEDED";
            job.update("Video ready. Download it now.");
            System.out.println("RIKSDO_RENDER_SUCCEEDED jobId=" + id);
        } catch (Exception ex) {
            job.status = "FAILED";
            job.error = ex.getMessage() == null ? "Image generation failed." : ex.getMessage();
            System.err.println("RIKSDO_RENDER_FAILED jobId=" + id + " error=" + job.error);
            job.update("Render failed.");
            if (root != null) deleteTree(root);
        }
    }

    private static String jsonString(String value) {
        StringBuilder escaped = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\' -> escaped.append("\\\\");
                case '"' -> escaped.append("\\\"");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> escaped.append(c);
            }
        }
        return escaped.append("\"").toString();
    }

    private byte[] generateImageRateLimited(String prompt, String ratio, Job job, int sceneNumber) throws Exception {
        // Requests stay sequential. Do not guess a provider-wide delay; retry only when
        // the provider explicitly signals throttling or a temporary server failure.
        int maxAttempts = 8;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                job.update("Generating AI image " + sceneNumber + " of " + job.total
                    + (attempt > 1 ? " (retry " + attempt + ")" : "") + "…");
                return generateImage(prompt, ratio);
            } catch (ProviderHttpException ex) {
                boolean freeQuotaWait = ex.statusCode == 402 && ex.retryAfterSeconds > 0;
                boolean shouldRetry = ex.statusCode == 429 || ex.statusCode >= 500 || freeQuotaWait;
                if (attempt == maxAttempts || !shouldRetry) throw ex;
                long delayMs = ex.retryAfterSeconds > 0
                    ? Math.min(ex.retryAfterSeconds * 1000L, 180_000L)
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
        ProviderHttpException(int statusCode, long retryAfterSeconds, String providerBody) {
            super("Free image provider returned HTTP " + statusCode
                + (retryAfterSeconds > 0 ? "; retry-after=" + retryAfterSeconds + " seconds" : "")
                + ". " + (providerBody == null || providerBody.isBlank()
                    ? (statusCode == 402 ? "Free quota or account limit may have been reached."
                        : "The service may be busy; please retry later.")
                    : "Provider response: " + providerBody));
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
            String providerBody = new String(response.body(), StandardCharsets.UTF_8)
                .replaceAll("\\s+", " ").trim();
            if (providerBody.length() > 500) providerBody = providerBody.substring(0, 500);
            throw new ProviderHttpException(response.statusCode(), retryAfter, providerBody);
        }
        if (!type.startsWith("image/") || response.body().length < 1000) {
            throw new IOException("Free image provider returned an invalid image response.");
        }
        return response.body();
    }

    private void run(List<String> command, Duration timeout) throws Exception {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        boolean done = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
        if (!done) {
            process.destroyForcibly();
            throw new IOException("Python OpenCV renderer timed out.");
        }
        if (process.exitValue() != 0) {
            String detail = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            throw new IOException("OpenCV Python renderer failed: " + detail);
        }
    }
    private void deleteTree(Path root) {
        try (var paths = Files.walk(root)) {
            paths.sorted((a,b) -> b.compareTo(a)).forEach(p -> { try { Files.deleteIfExists(p); } catch (IOException ignored) {} });
        } catch (IOException ignored) {}
    }
}
