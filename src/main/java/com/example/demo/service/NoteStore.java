package com.example.demo.service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.example.demo.model.Note;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Версионированный JSON, атомарная замена файла, бэкап и файловая блокировка. */
public class NoteStore implements AutoCloseable {
    public static final long MAX_FILE_BYTES = 20_000_000L;
    public static final int MAX_NOTES = 2000;

    public static final ObjectMapper JSON = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final Path file;
    private final FileChannel channel;
    private final FileLock lock;

    public NoteStore(Path file) throws IOException {
        this.file = file.toAbsolutePath();
        Files.createDirectories(this.file.getParent());
        Path lockFile = this.file.resolveSibling("notes.lock");
        this.channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        this.lock = acquireLock(this.channel);
    }

    private static FileLock acquireLock(FileChannel channel) throws IOException {
        try {
            FileLock candidate = channel.tryLock();
            if (candidate == null) {
                channel.close();
                throw new IOException("Эта папка заметок уже открыта в другом окне.");
            }
            return candidate;
        } catch (OverlappingFileLockException ex) {
            channel.close();
            throw new IOException("Эта папка заметок уже открыта в другом окне.");
        }
    }

    public List<Note> load() throws IOException {
        return Files.exists(file) ? read(file) : new ArrayList<>();
    }

    public static List<Note> read(Path source) throws IOException {
        if (Files.size(source) > MAX_FILE_BYTES) {
            throw new IOException("Файл больше 20 МБ. Для прототипа выберите меньший набор заметок.");
        }

        JsonNode root = JSON.readTree(source.toFile());
        if (root == null) {
            throw new IOException("Файл пуст.");
        }

        JsonNode array = extractNotesArray(root);
        List<Note> result = parseNotes(array);

        if (result.size() > MAX_NOTES) {
            throw new IOException("Прототип поддерживает до 2000 заметок.");
        }

        sanitizeLinks(result);
        return result;
    }

    private static JsonNode extractNotesArray(JsonNode root) throws IOException {
        if (!root.isArray() && root.path("version").asInt(-1) != 1) {
            throw new IOException("Неизвестная версия файла заметок.");
        }
        JsonNode array = root.isArray() ? root : root.path("notes");
        if (!array.isArray()) {
            throw new IOException("В файле отсутствует список заметок.");
        }
        return array;
    }

    private static List<Note> parseNotes(JsonNode array) throws IOException {
        List<Note> result = new ArrayList<>();
        Set<String> ids = new HashSet<>();

        for (JsonNode row : array) {
            if (!row.isObject()) {
                throw new IOException("Некорректная запись заметки.");
            }
            Note note = parseSingleNote(row);
            validateNote(note, ids);
            result.add(note);
        }
        return result;
    }

    private static Note parseSingleNote(JsonNode row) throws IOException {
        if (row.has("text") && !row.has("content")) {
            String text = row.path("text").asText("");
            String shortTitle = text.length() > 55 ? text.substring(0, 55) + "…" : text;
            Note imported = new Note(shortTitle, text, "импорт");
            imported.createdAt = row.path("createdAt").asText(imported.createdAt);
            return imported;
        }
        return JSON.treeToValue(row, Note.class);
    }

    private static void validateNote(Note note, Set<String> seenIds) throws IOException {
        boolean missingCoreFields = note.id == null
                || note.id.isBlank()
                || !seenIds.add(note.id)
                || note.title == null
                || note.content == null;
        boolean missingCollections = note.tags == null
                || note.links == null
                || note.attachments == null
                || note.attachments.contains(null)
                || note.tags.contains(null)
                || note.links.contains(null);

        if (missingCoreFields || missingCollections) {
            throw new IOException("Некорректная заметка или повторяющийся идентификатор.");
        }
    }

    private static void sanitizeLinks(List<Note> notes) {
        Set<String> validIds = new HashSet<>();
        for (Note note : notes) {
            validIds.add(note.id);
        }
        for (Note note : notes) {
            note.links.removeIf(targetId -> targetId.equals(note.id) || !validIds.contains(targetId));
        }
    }

    public void save(List<Note> notes) throws IOException {
        write(file, notes, true);
    }

    public static void write(Path path, List<Note> notes, boolean backup) throws IOException {
        Path target = path.toAbsolutePath();
        Files.createDirectories(target.getParent());

        ObjectNode root = JSON.createObjectNode();
        root.put("version", 1);
        root.set("notes", JSON.valueToTree(notes));

        Path tempFile = Files.createTempFile(target.getParent(), "notes-", ".tmp");
        try {
            JSON.writerWithDefaultPrettyPrinter().writeValue(tempFile.toFile(), root);
            if (Files.size(tempFile) > MAX_FILE_BYTES) {
                throw new IOException("Размер заметок превышает лимит прототипа 20 МБ. Сократите объём текста.");
            }
            if (backup && Files.exists(target)) {
                Path backupFile = target.resolveSibling(target.getFileName() + ".bak");
                Files.copy(target, backupFile, StandardCopyOption.REPLACE_EXISTING);
            }
            moveAtomically(tempFile, target);
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    private static void moveAtomically(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    @Override
    public void close() throws IOException {
        lock.release();
        channel.close();
    }
}