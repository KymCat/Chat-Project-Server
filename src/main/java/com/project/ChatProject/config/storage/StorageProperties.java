package com.project.ChatProject.config.storage;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "chat.storage")
public record StorageProperties(
        @NotNull DataSize maxImageSize,
        @NotNull DataSize maxFileSize,
        @NotNull int maxImageWidth,
        @NotNull int maxImageHeight,
        @NotNull long maxImagePixels
) {
}
