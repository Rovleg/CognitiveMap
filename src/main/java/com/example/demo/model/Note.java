package com.example.demo.model;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Модель заметки, не зависящая от UI и провайдеров поиска. */
public class Note {
    public String id = UUID.randomUUID().toString();
    public String title = "Новая заметка";
    public String content = "";
    public List<String> tags = new ArrayList<>();
    public List<String> links = new ArrayList<>();
    public List<Attachment> attachments = new ArrayList<>();
    public Double mapX;
    public Double mapY;
    public String createdAt = LocalDateTime.now().toString();
    public String updatedAt = createdAt;

    public Note() {
    }

    public Note(String title, String content, String... tags) {
        this.title = title;
        this.content = content;
        this.tags = new ArrayList<>(List.of(tags));
    }

    public String text() {
        return title + " " + content + " " + String.join(" ", tags);
    }

    @Override
    public String toString() {
        return title;
    }
}