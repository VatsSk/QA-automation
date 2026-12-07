package com.testingautomation.testautomation.controllers.userController;

import com.testingautomation.testautomation.dto.requestDto.CreateUserRequest;
import com.testingautomation.testautomation.dto.responseDto.UserResponse;
import com.testingautomation.testautomation.entities.User;
import com.testingautomation.testautomation.globalException.GlobalExceptionHandler;
import com.testingautomation.testautomation.repositories.userRepos.UserRepository;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserRepository userRepository;

    @PostMapping
    public ResponseEntity<UserResponse> createUser(@Valid @RequestBody CreateUserRequest request) {
        String username = request.getUsername().trim();
        if (userRepository.existsByUsername(username)) {
            throw new GlobalExceptionHandler.BadRequestException("Username already exists: " + username);
        }

        String role = (request.getRole() != null && !request.getRole().isBlank())
                ? request.getRole().trim()
                : "USER";
        String extensionId = (request.getExtensionId() != null && !request.getExtensionId().isBlank())
                ? request.getExtensionId().trim()
                : null;
        boolean enabled = request.getEnabled() == null || request.getEnabled();

        User user = User.builder()
                .username(username)
                .password(request.getPassword())
                .role(role)
                .extensionId(extensionId)
                .enabled(enabled)
                .build();

        User saved = userRepository.save(user);
        return ResponseEntity.status(HttpStatus.CREATED).body(UserResponse.from(saved));
    }

    @GetMapping("/{username}/extension")
    public ResponseEntity<Map<String, String>> getExtensionId(@PathVariable String username) {
        return userRepository.findByUsername(username)
                .map(user -> ResponseEntity.ok(Map.of("extensionId", user.getExtensionId() != null ? user.getExtensionId() : "")))
                .orElse(ResponseEntity.notFound().build());
    }


    @GetMapping("/isWorking")
    public String isDeployed(){
        return "ajay is established";
    }


    @PutMapping("/{username}/extension")
    public ResponseEntity<Map<String, String>> updateExtensionId(@PathVariable String username, @RequestBody Map<String, String> body) {
        return userRepository.findByUsername(username)
                .map(user -> {
                    user.setExtensionId(body.get("extensionId"));
                    userRepository.save(user);
                    return ResponseEntity.ok(Map.of("extensionId", user.getExtensionId()));
                })
                .orElse(ResponseEntity.notFound().build());
    }
}
