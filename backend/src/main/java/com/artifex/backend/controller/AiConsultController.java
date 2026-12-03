package com.artifex.backend.controller;

import com.artifex.backend.dto.request.AiConsultRequest;
import com.artifex.backend.dto.response.AiConsultResponse;
import com.artifex.backend.service.AiConsultService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Controller - Google Gemini AI for building PC
 * Endpoints:
 * - GET /api/ai/status : Kiểm tra trạng thái cấu hình Gemini API Key & Model
 * - POST /api/ai/consult : Tư vấn cấu hình PC theo ngân sách, nhu cầu dựa trên
 * kho linh kiện MySQL.
 */
@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class AiConsultController {

    private final AiConsultService aiConsultService;

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> getStatus() {
        return ResponseEntity.ok(aiConsultService.getStatus());
    }

    @PostMapping("/consult")
    public ResponseEntity<AiConsultResponse> consultBuild(@RequestBody(required = false) AiConsultRequest request) {
        AiConsultResponse response = aiConsultService.consultBuild(request);
        return ResponseEntity.ok(response);
    }
}
