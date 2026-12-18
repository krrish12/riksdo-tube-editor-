package com.riksdo.backend.video;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class VideoControllerValidationTest {
    @Autowired MockMvc mockMvc;

    @MockBean OmniVideoService videoService;

    @Test
    void rejectsClipDurationAboveGeminiLimit() throws Exception {
        mockMvc.perform(post("/api/v1/videos/generate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "prompt": "A cinematic landscape",
                      "aspectRatio": "9:16",
                      "durationSeconds": 16
                    }
                    """))
            .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsBlankVideoPrompt() throws Exception {
        mockMvc.perform(post("/api/v1/videos/generate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "prompt": " ",
                      "aspectRatio": "9:16",
                      "durationSeconds": 8
                    }
                    """))
            .andExpect(status().isBadRequest());
    }
}
