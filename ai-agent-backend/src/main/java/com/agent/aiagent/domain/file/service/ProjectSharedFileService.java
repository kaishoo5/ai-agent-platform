package com.agent.aiagent.domain.file.service;

import com.agent.aiagent.domain.chat.repository.ChatProjectRepository;
import com.agent.aiagent.domain.file.entity.ProjectSharedChunk;
import com.agent.aiagent.domain.file.entity.ProjectSharedFile;
import com.agent.aiagent.domain.file.entity.ProjectSharedFile.Status;
import com.agent.aiagent.domain.file.repository.ProjectSharedChunkRepository;
import com.agent.aiagent.domain.file.repository.ProjectSharedFileRepository;
import com.agent.aiagent.domain.usage.UsageContext;
import com.agent.aiagent.domain.usage.BudgetBlockedException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.*;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ExecutorService;

@Slf4j
@Service
public class ProjectSharedFileService {
    public record FileInfo(String id, String originalName, String extension, long size, LocalDateTime createdAt,
                           Status status, int chunkCount, String embeddingStatus, LocalDateTime analyzedAt,
                           String errorMessage, boolean mediaPreview) {}
    public record FileList(List<FileInfo> files, long totalSize) {}
    public record Preview(int chunkIndex, String content, Long startMillis, Long endMillis) {}
    public record Download(Resource resource, String filename, String extension) {}

    private static final Set<String> IMAGES = Set.of("png", "jpg", "jpeg", "gif", "webp");
    private final ChatProjectRepository projects;
    private final ProjectSharedFileRepository files;
    private final ProjectSharedChunkRepository chunks;
    private final ProjectFileAnalysis analysis;
    private final ExecutorService executor;
    private final TransactionTemplate tx;
    private final Path root;

    public ProjectSharedFileService(ChatProjectRepository projects, ProjectSharedFileRepository files,
                                    ProjectSharedChunkRepository chunks, ProjectFileAnalysis analysis,
                                    @Qualifier("chatExecutor") ExecutorService executor,
                                    PlatformTransactionManager manager, @Value("${app.file.upload-dir}") String uploadDirectory) {
        this.projects = projects;
        this.files = files;
        this.chunks = chunks;
        this.analysis = analysis;
        this.executor = executor;
        this.tx = new TransactionTemplate(manager);
        this.root = Path.of(uploadDirectory, "project-shared").toAbsolutePath().normalize();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverInterrupted() {
        // The existing application uses one backend process. Never resume a potentially paid job automatically.
        tx.executeWithoutResult(status -> files.recoverInterrupted(Status.ANALYZING, Status.FAILED,
                "서버 재시작으로 분석이 중단되었습니다. 다시 시도해 주세요."));
    }

    public FileList list(String projectId) {
        requireProject(projectId);
        List<FileInfo> result = files.findAllByProjectIdOrderByCreatedAtDesc(projectId).stream().map(this::info).toList();
        return new FileList(result, result.stream().mapToLong(FileInfo::size).sum());
    }

    public FileInfo detail(String projectId, String fileId) {
        return info(find(projectId, fileId));
    }

    public FileInfo upload(String projectId, MultipartFile file) {
        requireProject(projectId);
        try {
            ChatFileService.validateFile(file);
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.getMessage());
        }
        String name = file.getOriginalFilename();
        if (name == null || name.length() > 255 || name.contains("/") || name.contains("\\")
                || name.codePoints().anyMatch(Character::isISOControl)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "유효하지 않은 파일명입니다.");
        }
        String extension = ChatFileService.getExtension(name);
        Path staged = null;
        try {
            Files.createDirectories(root);
            staged = Files.createTempFile(root, "upload-", ".part");
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (var input = new DigestInputStream(file.getInputStream(), digest)) {
                Files.copy(input, staged, StandardCopyOption.REPLACE_EXISTING);
            }
            long size = Files.size(staged);
            if (size != file.getSize()) throw new IOException("Upload size mismatch");
            String hash = HexFormat.of().formatHex(digest.digest());
            Path stagedFile = staged;
            return tx.execute(status -> {
                projects.lock(projectId).orElseThrow(ProjectSharedFileService::notFound);
                if (files.existsByProjectIdAndContentHash(projectId, hash)) {
                    throw conflict("동일한 내용의 파일이 이미 등록되어 있습니다.");
                }
                String id = UUID.randomUUID().toString();
                Path target = target(projectId, id, extension);
                try {
                    Files.createDirectories(target.getParent());
                    Files.move(stagedFile, target);
                } catch (IOException ex) {
                    throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "파일을 저장하지 못했습니다.");
                }
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void afterCompletion(int completion) {
                        if (completion == STATUS_ROLLED_BACK) cleanup(target);
                    }
                });
                return info(files.saveAndFlush(new ProjectSharedFile(id, projectId, name, target.toString(),
                        extension, hash, size, IMAGES.contains(extension))));
            });
        } catch (IOException | NoSuchAlgorithmException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "파일을 저장하지 못했습니다.");
        } finally {
            if (staged != null) cleanup(staged);
        }
    }

    public FileInfo startAnalysis(String projectId, String fileId, boolean consent) {
        if (!consent) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "모델 분석 및 비용 발생 가능성에 동의해 주세요.");
        ProjectSharedFile file = tx.execute(status -> {
            ProjectSharedFile current = locked(projectId, fileId);
            if (current.getStatus() == Status.ANALYZING || current.getStatus() == Status.DELETE_PENDING) {
                throw conflict("파일이 분석 또는 삭제 중입니다.");
            }
            if (current.getStatus() == Status.PREVIEW_ONLY) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이미지 파일은 원본 보관 및 미리보기만 지원합니다.");
            }
            current.analyzing();
            return current;
        });
        try {
            executor.execute(() -> runAnalysis(file));
        } catch (RuntimeException ex) {
            fail(file, "분석 작업을 시작하지 못했습니다. 다시 시도해 주세요.");
            return detail(projectId, fileId);
        }
        return info(file);
    }

    private void runAnalysis(ProjectSharedFile file) {
        try (var ignored = UsageContext.root(null).open()) {
            if (!Files.isRegularFile(checkedPath(file), LinkOption.NOFOLLOW_LINKS)) throw new IOException("Missing file");
            List<ProjectSharedChunk> prepared = analysis.prepare(file);
            tx.executeWithoutResult(status -> {
                ProjectSharedFile current = locked(file.getProjectId(), file.getId());
                if (current.getStatus() != Status.ANALYZING) throw conflict("분석 상태가 변경되었습니다.");
                chunks.deleteForFile(file.getId());
                chunks.saveAll(prepared);
                chunks.flush();
                current.completed(prepared.size());
            });
        } catch (Exception ex) {
            log.warn("Project file analysis failed. fileId={}, type={}", file.getId(), ex.getClass().getSimpleName());
            fail(file, ex instanceof BudgetBlockedException
                    ? "AI 비용 한도로 분석이 차단되었습니다." : "파일 분석에 실패했습니다. 원본 또는 분석 환경을 확인해 주세요.");
        }
    }

    private void fail(ProjectSharedFile file, String error) {
        try {
            tx.executeWithoutResult(status -> {
                ProjectSharedFile current = locked(file.getProjectId(), file.getId());
                if (current.getStatus() == Status.ANALYZING) current.failed(error);
            });
        } catch (RuntimeException ex) {
            log.warn("Project file analysis status could not be saved. fileId={}", file.getId());
        }
    }

    public Preview preview(String projectId, String fileId, int index) {
        return tx.execute(status -> {
            ProjectSharedFile file = locked(projectId, fileId);
            if (file.getStatus() == Status.DELETE_PENDING || index < 0 || index >= file.getChunkCount()) throw notFound();
            var c = chunks.preview(fileId, index).orElseThrow(ProjectSharedFileService::notFound);
            return new Preview(c.getChunkIndex(), c.getContent(), c.getStartMillis(), c.getEndMillis());
        });
    }

    public Download download(String projectId, String fileId, boolean inline) {
        ProjectSharedFile file = find(projectId, fileId);
        if (file.getStatus() == Status.DELETE_PENDING || (inline && !mediaPreview(file.getExtension()))) throw notFound();
        Path path = checkedPath(file);
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw notFound();
        return new Download(new FileSystemResource(path), file.getOriginalName(), file.getExtension());
    }

    public void delete(String projectId, String fileId) {
        // Persist an idempotent deletion intent first: on filesystem/DB failure retry deletes the same path,
        // never a different project's data. A project stays protected by its file FK until final commit.
        tx.executeWithoutResult(status -> {
            ProjectSharedFile file = locked(projectId, fileId);
            if (file.getStatus() == Status.ANALYZING) throw conflict("분석 중인 파일은 삭제할 수 없습니다.");
            file.deleting();
        });
        tx.executeWithoutResult(status -> {
            var file = files.lock(projectId, fileId).orElse(null);
            if (file == null) return; // concurrent identical deletion completed
            if (file.getStatus() != Status.DELETE_PENDING) throw conflict("파일 삭제 상태가 변경되었습니다.");
            try {
                Files.deleteIfExists(checkedPath(file));
            } catch (IOException ex) {
                throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "원본 삭제에 실패했습니다. 다시 시도해 주세요.");
            }
            chunks.deleteForFile(fileId);
            files.delete(file);
            files.flush();
        });
    }

    private void requireProject(String id) {
        if (!projects.existsById(id)) throw notFound();
    }

    private ProjectSharedFile find(String projectId, String fileId) {
        return files.findByIdAndProjectId(fileId, projectId).orElseThrow(ProjectSharedFileService::notFound);
    }

    private ProjectSharedFile locked(String projectId, String fileId) {
        return files.lock(projectId, fileId).orElseThrow(ProjectSharedFileService::notFound);
    }

    private Path target(String projectId, String id, String extension) {
        Path path = root.resolve(projectId).resolve(id + "." + extension).normalize();
        if (!path.startsWith(root) || !path.getParent().equals(root.resolve(projectId))) throw notFound();
        return path;
    }

    private Path checkedPath(ProjectSharedFile file) {
        Path expected = target(file.getProjectId(), file.getId(), file.getExtension());
        if (!expected.equals(Path.of(file.getStoredPath()).toAbsolutePath().normalize())) throw notFound();
        return expected;
    }

    private void cleanup(Path path) {
        try { Files.deleteIfExists(path); }
        catch (IOException ex) { log.warn("Project file storage cleanup failed."); }
    }

    private FileInfo info(ProjectSharedFile file) {
        return new FileInfo(file.getId(), file.getOriginalName(), file.getExtension(), file.getSize(),
                file.getCreatedAt(), file.getStatus(), file.getChunkCount(),
                file.getAnalyzedAt() != null ? "COMPLETED" : file.getStatus() == Status.ANALYZING ? "PROCESSING" : "NOT_AVAILABLE",
                file.getAnalyzedAt(), file.getErrorMessage(), mediaPreview(file.getExtension()));
    }

    private static boolean mediaPreview(String extension) {
        return IMAGES.contains(extension) || "mp4".equals(extension);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "프로젝트 또는 공용 파일을 찾을 수 없습니다.");
    }
}
