package com.riksdo.backend.video;

import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/videos")
public class VideoMergeController {
    private final VideoMergeService mergeService;

    public VideoMergeController(VideoMergeService mergeService) {
        this.mergeService = mergeService;
    }

    @PostMapping(value = "/merge", consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
        produces = "video/mp4")
    public ResponseEntity<byte[]> merge(@RequestParam("clips") List<MultipartFile> clips) {
        byte[] video = mergeService.merge(clips);
        return ResponseEntity.ok()
            .contentType(MediaType.valueOf("video/mp4"))
            .header(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename("riksdo-project.mp4").build().toString())
            .body(video);
    }
}
