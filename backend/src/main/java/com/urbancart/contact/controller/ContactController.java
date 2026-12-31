package com.urbancart.contact.controller;

import com.urbancart.common.response.ApiResponse;
import com.urbancart.contact.entity.ContactMessage;
import com.urbancart.contact.repository.ContactMessageRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/contact")
@RequiredArgsConstructor
public class ContactController {
    private final ContactMessageRepository repository;

    @PostMapping
    public ApiResponse<ContactResponse> submit(@Valid @RequestBody ContactRequest request) {
        ContactMessage message = new ContactMessage();
        message.setName(request.name().trim());
        message.setEmail(request.email().trim().toLowerCase(Locale.ROOT));
        message.setTopic(request.topic().trim());
        message.setMessage(request.message().trim());
        message = repository.save(message);
        String ticketId = "VY-" + message.getId().toString().replace("-", "").substring(0, 5).toUpperCase(Locale.ROOT);
        return ApiResponse.ok(new ContactResponse(ticketId));
    }

    public record ContactRequest(
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Email @Size(max = 320) String email,
            @NotBlank @Size(max = 80) @com.fasterxml.jackson.annotation.JsonAlias("subject") String topic,
            @NotBlank @Size(min = 10, max = 4000) String message
    ) {
    }

    public record ContactResponse(String ticketId) {
    }
}
