package com.agent.aiagent.infra.filesystem;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Protect local workspace paths and model-facing source content independently of Tool routing. */
public final class LocalFileSafety {
    private static final Set<String> PRIVATE_DIRS = Set.of(".git", ".ssh", ".aws", ".gnupg", ".kube", ".secrets", ".docker", "secrets");
    private static final Pattern CONFIG = Pattern.compile("(?i)(?:\\.env(?:\\..*)?|application(?:-[^/]+)?\\.(?:properties|ya?ml)|\\.npmrc|\\.netrc|\\.pypirc|\\.git-credentials|gradle\\.properties|settings\\.xml|credentials(?:\\..*)?|secrets?\\.(?:json|properties|ya?ml|txt)|.*(?:private[-_]?key|credentials)[^/]*\\.(?:json|txt|properties|ya?ml))");
    private static final Pattern KEY_FILE = Pattern.compile("(?i)(?:.*\\.(?:pem|key|p12|pfx|jks|keystore|crt|cer|der|ppk|pkcs12|kdbx)|id_(?:rsa|ed25519|ecdsa)(?:\\.pub)?)");
    private static final Pattern SECRET_LITERAL = Pattern.compile(
            "(?im)(?:-----BEGIN [A-Z ]*PRIVATE KEY-----|(?:AKIA|ASIA)[A-Z0-9]{16}|AIza[a-z0-9_-]{20,}|gh[pousr]_[a-z0-9]{12,}|github_pat_[a-z0-9_]{12,}|sk-[a-z0-9]{12,}|eyJ[a-zA-Z0-9_-]{10,}\\.[a-zA-Z0-9_-]+\\."
                    + "|\\b(?:password|passwd|secret|api[_. -]?key|access[_. -]?token|refresh[_. -]?token|client[_. -]?secret|db[_. -]?password)\\b[\"']?\\s*[:=]\\s*[\"'](?!\\$\\{|\\[REDACTED\\])[^\"'\\r\\n]{2,}[\"']"
                    + "|^\\s*(?:[a-z0-9_.-]+[._-])?(?:password|passwd|secret|api[_.-]?key|access[_.-]?token|refresh[_.-]?token|client[_.-]?secret)\\s*[:=]\\s*(?!\\[REDACTED\\]|\\$\\{|null\\b|true\\b|false\\b|System\\.|process\\.)[^\\s;,{]+)");

    private LocalFileSafety() {}

    public static boolean sensitiveName(Path path) {
        if (path == null) return true;
        for (Path part : path) {
            String name = part.toString().toLowerCase(Locale.ROOT);
            if (PRIVATE_DIRS.contains(name) || CONFIG.matcher(name).matches() || KEY_FILE.matcher(name).matches()
                    || name.endsWith(".bak") || name.endsWith(".backup")) return true;
        }
        return false;
    }

    public static boolean redactedConfig(Path path) {
        return path != null && path.getFileName() != null && CONFIG.matcher(path.getFileName().toString()).matches()
                && !KEY_FILE.matcher(path.getFileName().toString()).matches();
    }

    /** Configured root may itself be a symlink; paths beneath it may not traverse symlinks. */
    public static boolean permits(Path root, Path target, boolean explicitConfig) {
        try {
            Path base = root.toAbsolutePath().normalize();
            Path candidate = target.toAbsolutePath().normalize();
            if (!candidate.startsWith(base)) return false;
            Path relative = base.relativize(candidate);
            if (!relative.toString().isEmpty() && sensitiveName(relative)
                    && !(explicitConfig && redactedConfig(relative)
                        && (relative.getParent() == null || !sensitiveName(relative.getParent())))) return false;
            Path realRoot = base.toRealPath();
            Path cursor = base;
            for (Path component : relative) {
                cursor = cursor.resolve(component);
                if (Files.isSymbolicLink(cursor)) return false;
                if (Files.exists(cursor, LinkOption.NOFOLLOW_LINKS)
                        && !cursor.toRealPath().startsWith(realRoot)) return false;
            }
            return true;
        } catch (IOException | RuntimeException ex) {
            return false;
        }
    }

    public static boolean sensitiveSourcePath(String value) {
        try {
            return value == null || value.isBlank() || sensitiveName(Path.of(value.replace('\\', '/')));
        } catch (RuntimeException ex) {
            return true;
        }
    }

    public static boolean safeIndexedSource(String content) {
        if (content == null) return false;
        for (String line : content.lines().limit(6).toList()) {
            if (line.strip().startsWith("SOURCE_PATH:")) {
                return !sensitiveSourcePath(line.strip().substring("SOURCE_PATH:".length()).strip()) && !containsSecret(content);
            }
        }
        return true; // ordinary document chunks are governed by their existing RAG consent policy
    }

    public static boolean containsSecret(String content) {
        return content != null && SECRET_LITERAL.matcher(content).find();
    }

    /** Fail closed on obvious secrets in ordinary source before they can reach any model. */
    public static String requireSafeSource(String content) {
        if (containsSecret(content)) throw new SecurityException("민감한 자격증명이 포함된 소스는 모델에 전달할 수 없습니다.");
        return content;
    }

    /** Only keys (not values, comments, continuation lines or nested scalar content) leave an explicit config read. */
    public static String configSummary(String content) {
        return "민감 설정 파일의 원문은 전달하지 않습니다. 안전한 구조 정보만 표시합니다.\n"
                + "전체 줄 수: " + content.lines().count() + "\n"
                + "설정 키:\n" + content.lines()
                .filter(line -> !line.startsWith(" ") && !line.startsWith("\t"))
                .map(line -> line.split("[:=]", 2))
                .filter(parts -> parts.length == 2 && parts[0].strip().matches("[A-Za-z_][A-Za-z0-9_.-]{0,100}")
                        && !containsSecret(parts[0]))
                .map(parts -> parts[0].strip() + " = [REDACTED]")
                .distinct().limit(100).collect(java.util.stream.Collectors.joining("\n"));
    }

    public static boolean explicitlyNamed(String question, Path path) {
        if (question == null || path == null || path.getFileName() == null) return false;
        String name = path.getFileName().toString();
        return Pattern.compile("(?iu)(?<![\\p{L}\\p{N}_.-])" + Pattern.quote(name) + "(?=$|[^\\p{L}\\p{N}_.-]|(?:을|를|의|에서|만|에|이|가|은|는)(?=\\s|$))")
                .matcher(question).find();
    }
}
