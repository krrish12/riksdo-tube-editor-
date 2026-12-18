package com.riksdo.backend.video;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class VideoMergeServiceTest {
    private final VideoMergeService service = new VideoMergeService();

    @Test
    void requiresAtLeastTwoSceneClips() {
        MockMultipartFile oneClip = new MockMultipartFile(
            "clips", "scene.mp4", "video/mp4", new byte[] {1, 2, 3}
        );
        ResponseStatusException error = assertThrows(
            ResponseStatusException.class, () -> service.merge(List.of(oneClip))
        );
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
    }

    @Test
    void rejectsNonVideoUploadsBeforeStartingFfmpeg() {
        MockMultipartFile image = new MockMultipartFile(
            "clips", "not-video.jpg", "image/jpeg", new byte[] {1, 2, 3}
        );
        MockMultipartFile clip = new MockMultipartFile(
            "clips", "scene.mp4", "video/mp4", new byte[] {1, 2, 3}
        );
        ResponseStatusException error = assertThrows(
            ResponseStatusException.class, () -> service.merge(List.of(image, clip))
        );
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
    }

    @Test
    void rejectsEmptySceneFiles() {
        MockMultipartFile first = new MockMultipartFile(
            "clips", "empty.mp4", "video/mp4", new byte[0]
        );
        MockMultipartFile second = new MockMultipartFile(
            "clips", "scene.mp4", "video/mp4", new byte[] {1, 2, 3}
        );
        ResponseStatusException error = assertThrows(
            ResponseStatusException.class, () -> service.merge(List.of(first, second))
        );
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
    }
}
