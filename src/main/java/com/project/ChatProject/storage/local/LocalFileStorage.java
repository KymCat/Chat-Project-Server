package com.project.ChatProject.storage.local;

import com.project.ChatProject.exception.CustomException;
import com.project.ChatProject.exception.ErrorCode;
import com.project.ChatProject.storage.FileStorage;
import com.project.ChatProject.storage.StorageCategory;
import com.project.ChatProject.storage.StoredFile;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.InputStreamSource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

@Slf4j
@Component
@Profile("local")
public class LocalFileStorage implements FileStorage {

    private final Path root;

    public LocalFileStorage(
            @Value("${chat.storage.local-root}")
            Path root
    ) {
        this.root = root
                .toAbsolutePath()
                .normalize();
    }

    @PostConstruct
    void init() {
        try {
            Files.createDirectories(root);
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Local 첨부파일 저장 디렉터리를 생성할 수 없습니다:" + root,
                    exception
            );
        }
    }

    @Override
    public StoredFile store(
            MultipartFile file,
            StorageCategory category
    ) {
        return store(
                file,
                resolveOriginalName(file),
                resolveContentType(file),
                file.getSize(),
                category
        );
    }

    @Override
    public StoredFile store(
            byte[] content,
            String originalName,
            String contentType,
            StorageCategory category
    ) {
        return store(
                new ByteArrayResource(content),
                originalName,
                contentType,
                content.length,
                category
        );
    }

    private StoredFile store(
            InputStreamSource source,
            String originalName,
            String contentType,
            long sizeBytes,
            StorageCategory category
    ) {
        String storageKey =
                createStorageKey(category);

        Path target =
                resolveStorageKey(storageKey);

        boolean targetCreated = false;

        try {
            Files.createDirectories(
                    target.getParent()
            );

            try (
                    InputStream inputStream =
                            source.getInputStream();
                    OutputStream outputStream =
                            Files.newOutputStream(
                                    target,
                                    StandardOpenOption.CREATE_NEW,
                                    StandardOpenOption.WRITE
                            )
            ) {
                targetCreated = true;

                inputStream.transferTo(
                        outputStream
                );
            }

            return new StoredFile(
                    storageKey,
                    originalName,
                    contentType,
                    sizeBytes
            );
        } catch (IOException exception) {
            log.error(
                    "Local attachment store failed, storageKey={}",
                    storageKey,
                    exception
            );

            if (targetCreated) {
                deleteQuietly(target);
            }

            throw new CustomException(
                    ErrorCode.STORAGE_OPERATION_FAILED
            );
        }
    }

    @Override
    public Resource load(String storageKey) {
        Path target = resolveStorageKey(storageKey);

        // 해당 경로가 실제로 존재하는 일반 파일인지 확인
        if (!Files.isRegularFile(target)) {
            throw new CustomException(
                    ErrorCode.STORAGE_OBJECT_NOT_FOUND
            );
        }

        return new FileSystemResource(target);
    }

    @Override
    public void delete(String storageKey) {
        Path target = resolveStorageKey(storageKey);

        try {
            Files.deleteIfExists(target);
        } catch (IOException exception) {
            log.error(
                    "Local attachment delete failed, storageKey={}",
                    storageKey,
                    exception
            );

            throw new CustomException(
                    ErrorCode.STORAGE_OPERATION_FAILED
            );
        }

    }

    private String createStorageKey(StorageCategory category) {
        LocalDate currentDate = LocalDate.now(ZoneOffset.UTC);

        return "%s/%d/%02d/%02d/%s".formatted(
                category.getPrefix(),
                currentDate.getYear(),
                currentDate.getMonthValue(),
                currentDate.getDayOfMonth(),
                UUID.randomUUID()
        );
    }

    /**
     * storageKey를 root 아래의 절대 파일 경로로 반환
     * @param storageKey
     * @return 절대 파일 경로
     */
    private Path resolveStorageKey(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) {
            throw new CustomException(
                    ErrorCode.INVALID_STORAGE_KEY
            );
        }

        try {
            Path target = root.resolve(storageKey).normalize();

            if (!target.startsWith(root)) {
                throw new CustomException(
                        ErrorCode.INVALID_STORAGE_KEY
                );
            }

            return target;
        } catch (InvalidPathException exception) {
            log.error(
                    "Invalid attachment storage key, storageKey={}",
                    storageKey,
                    exception
            );

            throw new CustomException(
                    ErrorCode.INVALID_STORAGE_KEY
            );
        }

    }

    /**
     * 원본 파일이름 반환
     * @param file
     * @return 원본 파일이름
     */
    private String resolveOriginalName(MultipartFile file) {
        String originalName = file.getOriginalFilename();

        if (originalName == null || originalName.isBlank()) {
            return "file";
        }

        String normalizeName = originalName.replace('\\', '/');
        int separatorIndex = normalizeName.lastIndexOf('/');

        String fileName = separatorIndex >= 0
                ? normalizeName.substring(separatorIndex + 1)
                : normalizeName;

        return fileName.isBlank() ? "file" : fileName;
    }

    /**
     * 파일에 대한 타입을 반환
     * @param file
     * @return 파일 타입
     */
    private String resolveContentType(MultipartFile file) {
        String contentType = file.getContentType();

        return contentType == null || contentType.isBlank()
                ? MediaType.APPLICATION_OCTET_STREAM_VALUE
                : contentType;
    }

    /**
     * 파일이 존재하면 삭제
     * @param target
     */
    private void deleteQuietly(Path target) {
        try {
            Files.deleteIfExists(target);
        } catch (IOException cleanupException) {
            log.warn(
                    "Failed to clean up attachment after store failure, path={}",
                    target,
                    cleanupException
            );
        }
    }
}
