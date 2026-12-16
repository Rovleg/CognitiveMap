package com.example.demo.model;

import java.io.IOException;
import java.net.IDN;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Вложение заметки: либо скопированный локальный файл, либо внешняя ссылка. */
public record Attachment(String name, String folder, String url) {
    private static final Set<String> DIRECT_OPEN_EXTENSIONS = Set.of(
            "pdf", "txt", "rtf", "doc", "docx", "xls", "xlsx", "csv", "ppt", "pptx",
            "odt", "ods", "odp", "png", "jpg", "jpeg", "gif", "bmp", "webp", "heic",
            "tiff", "mp3", "wav", "flac", "m4a", "mp4", "mkv", "mov", "avi", "webm",
            "zip", "rar", "7z"
    );

    public Attachment {
        boolean hasFolder = folder != null;
        boolean hasUrl = url != null;
        if (name == null || name.isBlank() || hasFolder == hasUrl) {
            throw new IllegalArgumentException("Неверная запись вложения.");
        }
        if (hasFolder) {
            validateFileAttachment(name, folder);
        } else {
            url = normalizeAddress(url).toASCIIString();
        }
    }

    private static void validateFileAttachment(String fileName, String folderName) {
        boolean validUuid = UUID.fromString(folderName).toString().equals(folderName);
        boolean invalidName = fileName.contains("/")
                || fileName.contains("\\")
                || fileName.contains(":")
                || fileName.equals(".")
                || fileName.equals("..")
                || fileName.endsWith(".")
                || fileName.endsWith(" ");
        if (!validUuid || invalidName) {
            throw new IllegalArgumentException("Неверное имя файла.");
        }
    }

    public static Attachment link(String title, String value) {
        URI uri = normalizeAddress(value);
        String displayName = title.isBlank() ? value.strip() : title.strip();
        return new Attachment(displayName, null, uri.toASCIIString());
    }

    /** Если протокол не указан, добавляет HTTPS и поддерживает кириллические домены. */
    public static URI normalizeAddress(String value) {
        String raw = value.strip();
        if (!raw.matches("(?i)^https?://.*")) {
            raw = "https://" + raw;
        }

        URI uri = URI.create(raw);
        String authority = uri.getRawAuthority();
        if (authority == null || authority.contains("@") || authority.contains("%") || authority.endsWith(":")) {
            throw new IllegalArgumentException("Проверьте адрес сайта.");
        }

        if (!authority.startsWith("[")) {
            uri = encodeDomainToAscii(raw, authority);
        }

        if (uri.getHost() == null || uri.getPort() > 65535 || uri.getPort() == 0 || uri.getUserInfo() != null) {
            throw new IllegalArgumentException("Проверьте адрес сайта.");
        }
        return uri;
    }

    private static URI encodeDomainToAscii(String raw, String authority) {
        int portSeparator = authority.lastIndexOf(':');
        String domain = portSeparator < 0 ? authority : authority.substring(0, portSeparator);
        String asciiDomain = IDN.toASCII(domain, IDN.USE_STD3_ASCII_RULES);
        if (!asciiDomain.contains(".") && !asciiDomain.equalsIgnoreCase("localhost")) {
            throw new IllegalArgumentException("Укажите домен сайта.");
        }
        int schemeEnd = raw.indexOf("//") + 2;
        return URI.create(raw.substring(0, schemeEnd) + asciiDomain + raw.substring(schemeEnd + domain.length()));
    }

    public static Attachment copy(Path source, Path root) throws IOException {
        if (!Files.isRegularFile(source)) {
            throw new IOException("Выберите отдельный файл. " + source);
        }

        String fileName = source.getFileName().toString();
        String subFolder = UUID.randomUUID().toString();
        Attachment item = new Attachment(fileName, subFolder, null);

        Files.createDirectories(root);
        if (!isPlainDirectory(root)) {
            throw new IOException("Проверьте папку вложений " + root);
        }

        Path targetDir = Files.createDirectory(root.resolve(item.folder));
        Path targetFile = targetDir.resolve(item.name);
        try {
            Files.copy(source, targetFile);
            return item;
        } catch (IOException ex) {
            Files.deleteIfExists(targetFile);
            Files.deleteIfExists(targetDir);
            throw ex;
        }
    }

    public Path resolveFile(Path root) throws IOException {
        Path dir = root.resolve(folder);
        Path path = dir.resolve(name);
        if (!isPlainDirectory(root) || !isPlainDirectory(dir) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Не найдена доступная копия файла. Проверьте папку " + path.getParent());
        }
        return path;
    }

    private static boolean isPlainDirectory(Path dir) throws IOException {
        BasicFileAttributes attrs = Files.readAttributes(dir, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        return attrs.isDirectory() && !attrs.isOther() && !attrs.isSymbolicLink();
    }

    public boolean openDirectly() {
        int dotIndex = name.lastIndexOf('.');
        if (dotIndex < 0 || dotIndex == name.length() - 1) {
            return false;
        }
        String ext = name.substring(dotIndex + 1).toLowerCase(Locale.ROOT);
        return DIRECT_OPEN_EXTENSIONS.contains(ext);
    }
}